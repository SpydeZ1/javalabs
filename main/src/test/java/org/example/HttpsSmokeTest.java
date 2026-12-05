package org.example;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:translation-tls-test;MODE=PostgreSQL",
        "app.jwt.secret=isolated-tls-smoke-test-secret-0123456789"
})
@ActiveProfiles({"test", "https"})
@EnabledIfEnvironmentVariable(named = "LAB_TLS_TEST", matches = "true")
class HttpsSmokeTest {
    @LocalServerPort
    private int port;

    @Test
    void servesHttpsWithOnlyCourseRootTrustedAndValidSans() throws Exception {
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        try (InputStream pem = Files.newInputStream(Path.of(".tls/course-root-ca.crt"))) {
            trust.setCertificateEntry("course-root", CertificateFactory.getInstance("X.509").generateCertificate(pem));
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trust);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null, factory.getTrustManagers(), null);
        HttpClient client = HttpClient.newBuilder().sslContext(ssl).build();
        for (String host : new String[]{"localhost", "127.0.0.1"}) {
            HttpResponse<String> response = client.send(HttpRequest.newBuilder(
                    URI.create("https://" + host + ":" + port + "/api/auth/csrf")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("X-XSRF-TOKEN");
            assertThat(response.sslSession().orElseThrow().getProtocol()).isIn("TLSv1.2", "TLSv1.3");
        }
    }
}
