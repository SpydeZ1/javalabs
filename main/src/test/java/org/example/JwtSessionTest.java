package org.example;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.model.SessionStatus;
import org.example.model.UserRole;
import org.example.model.UserSession;
import org.example.repository.UserSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JwtSessionTest extends ApiTestBase {

    @Autowired
    private UserSessionRepository sessionRepository;

    private MvcResult login(String username, String password) throws Exception {
        return mockMvc.perform(post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"%s","password":"%s","deviceId":"test-device"}
                        """.formatted(username, password))).andReturn();
    }

    private MvcResult refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"%s\"}".formatted(refreshToken))).andReturn();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private List<UserSession> sessions(String username) {
        return sessionRepository.findAll().stream()
                .filter(s -> s.getUsername().equals(username))
                .sorted(Comparator.comparing(UserSession::getAccessTokenExpiry))
                .toList();
    }

    @Test
    void fullRefreshScenario() throws Exception {
        Account account = account(UserRole.TRANSLATOR);

        MvcResult loginResult = login(account.username(), PASSWORD);
        assertEquals(200, loginResult.getResponse().getStatus());
        String access1 = body(loginResult).path("accessToken").asText();
        String refresh1 = body(loginResult).path("refreshToken").asText();
        List<UserSession> afterLogin = sessions(account.username());
        assertEquals(1, afterLogin.size());
        assertEquals(SessionStatus.ACTIVE, afterLogin.get(0).getStatus());
        assertEquals("test-device", afterLogin.get(0).getDeviceId());

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + access1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(account.username()));

        MvcResult refreshed = refresh(refresh1);
        assertEquals(200, refreshed.getResponse().getStatus());
        String access2 = body(refreshed).path("accessToken").asText();
        String refresh2 = body(refreshed).path("refreshToken").asText();
        assertNotEquals(access1, access2);
        assertNotEquals(refresh1, refresh2);
        List<UserSession> afterRefresh = sessions(account.username());
        assertEquals(2, afterRefresh.size());
        assertEquals(1, afterRefresh.stream().filter(s -> s.getStatus() == SessionStatus.USED).count());
        assertEquals(1, afterRefresh.stream().filter(s -> s.getStatus() == SessionStatus.ACTIVE).count());

        MvcResult replay = refresh(refresh1);
        assertEquals(401, replay.getResponse().getStatus());
        assertEquals(false, replay.getResponse().getContentAsString().contains("accessToken"));

        List<UserSession> afterReplay = sessions(account.username());
        assertEquals(2, afterReplay.size());
        assertEquals(1, afterReplay.stream().filter(s -> s.getStatus() == SessionStatus.REVOKED).count());
        assertEquals(1, afterReplay.stream().filter(s -> s.getStatus() == SessionStatus.ACTIVE).count());
        assertEquals(refresh2, afterReplay.stream()
                .filter(s -> s.getStatus() == SessionStatus.ACTIVE).findFirst().orElseThrow().getRefreshToken());
    }

    @Test
    void onlyOneConcurrentExchangeOfTheSameRefreshSucceeds() throws Exception {
        Account account = account(UserRole.TRANSLATOR);
        JsonNode pair = body(login(account.username(), PASSWORD));
        String refreshToken = pair.path("refreshToken").asText();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> exchange = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Refresh start barrier timed out");
                }
                return refresh(refreshToken).getResponse().getStatus();
            };
            var first = executor.submit(exchange);
            var second = executor.submit(exchange);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            var statuses = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
            assertEquals(List.of(200, 401), statuses.stream().sorted().toList());
            var rows = sessions(account.username());
            assertEquals(2, rows.size());
            assertEquals(SessionStatus.REVOKED, rows.stream()
                    .filter(row -> row.getRefreshToken().equals(refreshToken)).findFirst().orElseThrow().getStatus());
            assertEquals(1, rows.stream().filter(row -> row.getStatus() == SessionStatus.ACTIVE).count());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void loginFailures() throws Exception {
        Account account = account(UserRole.TRANSLATOR);
        assertEquals(401, login(account.username(), "Wrong#Pass123").getResponse().getStatus());
        assertEquals(401, login("nobody-" + account.username(), PASSWORD).getResponse().getStatus());
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"abc\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(0, sessions(account.username()).size());
    }

    @Test
    void registerIssuesPairAndRejectsDuplicate() throws Exception {
        String username = unique("jwtreg");
        String json = """
                {"username":"%s","email":"%s@studio.local","password":"%s","role":"ADMIN"}
                """.formatted(username, username, PASSWORD);
        mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
        assertEquals(UserRole.TRANSLATOR, userRepository.findByUsername(username).orElseThrow().getRole());
        assertEquals(1, sessions(username).size());

        mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isConflict());
        assertEquals(1, sessions(username).size());
    }

    @Test
    void tokenTypesAreNotInterchangeable() throws Exception {
        Account account = account(UserRole.TRANSLATOR);
        JsonNode pair = body(login(account.username(), PASSWORD));
        String access = pair.path("accessToken").asText();
        String refresh = pair.path("refreshToken").asText();

        assertEquals(401, refresh(access).getResponse().getStatus());
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + refresh))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer garbage"))
                .andExpect(status().isUnauthorized());
        assertEquals(401, refresh("garbage").getResponse().getStatus());
        assertEquals(1, sessions(account.username()).size());
    }

    @Test
    void bearerRequestsDoNotNeedCsrfToken() throws Exception {
        Account account = account(UserRole.TRANSLATOR);
        String access = body(login(account.username(), PASSWORD)).path("accessToken").asText();
        mockMvc.perform(post("/api/translation-projects")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Проект\",\"targetLanguage\":\"en\",\"ownerId\":%d}".formatted(account.id())))
                .andExpect(status().isCreated());
    }
}
