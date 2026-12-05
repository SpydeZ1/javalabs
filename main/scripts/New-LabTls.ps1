#requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[\p{L}\p{Nd}-]{1,48}$')][string]$StudentId,
    [Parameter(Mandatory)][string]$RootCertificate,
    [Parameter(Mandatory)][string]$CourseKeyStore,
    [ValidateRange(2, 180)][int]$Days = 30
)
$ErrorActionPreference = 'Stop'
if (-not $env:COURSE_CA_PASSWORD -or $env:TLS_KEY_STORE_PASSWORD.Length -lt 12) {
    throw 'Set COURSE_CA_PASSWORD and TLS_KEY_STORE_PASSWORD (at least 12 characters).'
}
$project = Split-Path -Parent $PSScriptRoot
$root = (Resolve-Path -LiteralPath $RootCertificate).Path
$course = (Resolve-Path -LiteralPath $CourseKeyStore).Path
$out = Join-Path $project '.tls'
if ((Test-Path -LiteralPath $out) -and (Get-ChildItem -LiteralPath $out -Force | Select-Object -First 1)) {
    throw "Refusing to overwrite $out; archive it before renewing."
}
$keytool = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/keytool' } else { (Get-Command keytool).Source }
function Invoke-Keytool {
    & $keytool @args
    if ($LASTEXITCODE -ne 0) { throw "keytool failed ($LASTEXITCODE): $($args[0])" }
}
# Keep partial output separate and publish only after the whole chain is built.
$work = Join-Path $project ".tls/$([guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Path $work | Out-Null
$env:LAB_INTERMEDIATE_PASSWORD = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
try {
    $intermediate = Join-Path $work 'student-issuing-ca.p12'
    $server = Join-Path $work 'translation-server.p12'
    $caCsr = Join-Path $work 'student-issuing-ca.csr'
    $serverCsr = Join-Path $work 'translation-server.csr'
    $courseCert = Join-Path $work 'course-issuing-ca.crt'
    $caCert = Join-Path $work 'student-issuing-ca.crt'
    $leafCert = Join-Path $work 'translation-server.crt'
    $ca = 'student-issuing-ca'; $leaf = 'translation-server'
    $daysLeaf = $Days - 1
    Invoke-Keytool -exportcert -rfc -alias courseca -keystore $course -storetype PKCS12 '-storepass:env' COURSE_CA_PASSWORD -file $courseCert
    function Read-Certificate([string]$path) {
        $pem = [IO.File]::ReadAllText($path) -replace '-----BEGIN CERTIFICATE-----|-----END CERTIFICATE-----', ''
        [System.Security.Cryptography.X509Certificates.X509Certificate2]::new([Convert]::FromBase64String($pem))
    }
    $rootX509 = Read-Certificate $root
    $courseX509 = Read-Certificate $courseCert
    try {
        $now = Get-Date
        foreach ($cert in $rootX509, $courseX509) {
            if ($now -lt $cert.NotBefore -or $now.AddDays($Days).AddMinutes(5) -gt $cert.NotAfter) {
                throw 'Requested validity does not fit the course CA validity; check local clock or reduce -Days.'
            }
        }
    } finally { $rootX509.Dispose(); $courseX509.Dispose() }
    Invoke-Keytool -genkeypair -alias $ca -keyalg RSA -keysize 3072 -dname "CN=Translation Lab Issuing CA $StudentId,O=Translation Studio" -keystore $intermediate -storetype PKCS12 '-storepass:env' LAB_INTERMEDIATE_PASSWORD
    Invoke-Keytool -certreq -alias $ca -keystore $intermediate '-storepass:env' LAB_INTERMEDIATE_PASSWORD -file $caCsr
    Invoke-Keytool -gencert -rfc -alias courseca -keystore $course '-storepass:env' COURSE_CA_PASSWORD '-keypass:env' COURSE_CA_PASSWORD -infile $caCsr -outfile $caCert -validity $Days -sigalg SHA384withRSA -ext 'BC:critical=ca:true,pathlen:0' -ext 'KU:critical=keyCertSign,cRLSign'
    Invoke-Keytool -importcert -noprompt -alias course-root -file $root -keystore $intermediate '-storepass:env' LAB_INTERMEDIATE_PASSWORD
    Invoke-Keytool -importcert -noprompt -alias $ca -file $caCert -keystore $intermediate '-storepass:env' LAB_INTERMEDIATE_PASSWORD

    Invoke-Keytool -genkeypair -alias $leaf -keyalg RSA -keysize 2048 -dname "CN=Translation API $StudentId,O=Translation Studio" -keystore $server -storetype PKCS12 '-storepass:env' TLS_KEY_STORE_PASSWORD
    Invoke-Keytool -certreq -alias $leaf -keystore $server '-storepass:env' TLS_KEY_STORE_PASSWORD -file $serverCsr
    Invoke-Keytool -gencert -rfc -alias $ca -keystore $intermediate '-storepass:env' LAB_INTERMEDIATE_PASSWORD -infile $serverCsr -outfile $leafCert -validity $daysLeaf -sigalg SHA384withRSA -ext 'BC:critical=ca:false' -ext 'KU:critical=digitalSignature,keyEncipherment' -ext 'EKU=serverAuth' -ext 'SAN=DNS:localhost,IP:127.0.0.1'
    Invoke-Keytool -importcert -noprompt -alias course-root -file $root -keystore $server '-storepass:env' TLS_KEY_STORE_PASSWORD
    Invoke-Keytool -importcert -noprompt -alias $leaf -file $leafCert -keystore $server '-storepass:env' TLS_KEY_STORE_PASSWORD

    Invoke-Keytool -exportcert -rfc -alias $ca -file (Join-Path $out 'student-issuing-ca.crt') -keystore $intermediate '-storepass:env' LAB_INTERMEDIATE_PASSWORD
    Invoke-Keytool -exportcert -rfc -alias $leaf -file (Join-Path $out 'translation-server.crt') -keystore $server '-storepass:env' TLS_KEY_STORE_PASSWORD
    Copy-Item -LiteralPath $root -Destination (Join-Path $out 'course-root-ca.crt')
    Copy-Item -LiteralPath $courseCert -Destination $out
    Copy-Item -LiteralPath $server -Destination $out
    Write-Host "TLS artifacts: $out. The student's CA private key is temporary and is not retained."
} finally {
    Remove-Item Env:LAB_INTERMEDIATE_PASSWORD -ErrorAction SilentlyContinue
    $resolvedWork = (Resolve-Path -LiteralPath $work).Path
    if ($resolvedWork -eq $work -and (Split-Path -Parent $resolvedWork) -eq $out) {
        Remove-Item -LiteralPath $resolvedWork -Recurse -Force
    }
}
