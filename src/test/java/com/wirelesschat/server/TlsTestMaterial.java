package com.wirelesschat.server;

import com.wirelesschat.common.TlsConfiguration;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.concurrent.TimeUnit;

final class TlsTestMaterial {
    private static final String PASSWORD = "test-only-password";

    final SSLContext server;
    final SSLContext client;

    TlsTestMaterial(Path directory) throws IOException, InterruptedException, GeneralSecurityException {
        Path keyStore = directory.resolve("server.p12");
        Path certificate = directory.resolve("server.crt");
        Path trustStore = directory.resolve("trust.p12");
        run("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "1", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
                "-storetype", "PKCS12", "-keystore", keyStore.toString(), "-storepass:env", "TEST_KEYSTORE_PASSWORD",
                "-keypass:env", "TEST_KEYSTORE_PASSWORD");
        run("-exportcert", "-rfc", "-alias", "server", "-keystore", keyStore.toString(),
                "-storepass:env", "TEST_KEYSTORE_PASSWORD", "-file", certificate.toString());
        run("-importcert", "-noprompt", "-alias", "server", "-storetype", "PKCS12",
                "-keystore", trustStore.toString(), "-storepass:env", "TEST_KEYSTORE_PASSWORD",
                "-file", certificate.toString());
        server = TlsConfiguration.server(keyStore, PASSWORD.toCharArray());
        client = TlsConfiguration.client(trustStore, PASSWORD.toCharArray());
    }

    private static void run(String... args) throws IOException, InterruptedException {
        String executable = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool").toString();
        String[] command = new String[args.length + 1];
        command[0] = executable;
        System.arraycopy(args, 0, command, 1, args.length);
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().put("TEST_KEYSTORE_PASSWORD", PASSWORD);
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("keytool timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (process.exitValue() != 0) {
            throw new IOException("keytool failed: " + output);
        }
    }
}
