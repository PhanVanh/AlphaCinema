package util;

import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Base64;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

public final class RememberedLogin {
    private static final Path FILE = Path.of(".alpha-cinema", "remembered-login.properties");

    public record Entry(String username, char[] password) {}

    private RememberedLogin() {}

    public static Entry load() throws IOException {
        Properties stored = read();
        String username = stored.getProperty("username");
        String protectedPassword = stored.getProperty("password");
        if (username == null || protectedPassword == null) return null;
        byte[] plain = protect("Unprotect", Base64.getDecoder().decode(protectedPassword));
        CharBuffer decoded = StandardCharsets.UTF_8.decode(java.nio.ByteBuffer.wrap(plain));
        try {
            char[] password = new char[decoded.remaining()];
            decoded.get(password);
            return new Entry(username,password);
        } finally {
            Arrays.fill(plain,(byte) 0);
            if (decoded.hasArray()) Arrays.fill(decoded.array(),'\0');
        }
    }

    public static void save(String username, char[] password) throws IOException {
        var encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
        byte[] plain = new byte[encoded.remaining()];
        encoded.get(plain);
        Properties stored = new Properties();
        try {
            stored.setProperty("username",username);
            stored.setProperty("password",Base64.getEncoder().encodeToString(protect("Protect",plain)));
        } finally {
            Arrays.fill(plain,(byte) 0);
            if (encoded.hasArray()) Arrays.fill(encoded.array(),(byte) 0);
        }
        Files.createDirectories(FILE.getParent());
        Path temp = Files.createTempFile(FILE.getParent(),"remembered-login-",".tmp");
        try {
            try (var out = Files.newOutputStream(temp)) { stored.store(out,"Alpha Cinema"); }
            try {
                Files.move(temp,FILE,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp,FILE,StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }

    public static void updatePassword(String username, char[] password) throws IOException {
        if (username.equalsIgnoreCase(read().getProperty("username"))) {
            clear();
            save(username,password);
        }
    }

    public static void clear() throws IOException {
        Files.deleteIfExists(FILE);
    }

    private static Properties read() throws IOException {
        Properties stored = new Properties();
        if (Files.exists(FILE)) {
            try (var in = Files.newInputStream(FILE)) { stored.load(in); }
        }
        return stored;
    }

    private static byte[] protect(String operation, byte[] input) throws IOException {
        String script = """
            $ErrorActionPreference='Stop'
            Add-Type -AssemblyName System.Security
            $bytes=[Convert]::FromBase64String([Console]::In.ReadToEnd())
            $result=[Security.Cryptography.ProtectedData]::%s($bytes,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
            [Console]::Out.Write([Convert]::ToBase64String($result))
            """.formatted(operation);
        Path powershell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        Process process = new ProcessBuilder(powershell.toString(),"-NoProfile","-NonInteractive","-Command",script)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        byte[] encoded = Base64.getEncoder().encode(input);
        try {
            try (var out = process.getOutputStream()) { out.write(encoded); }
            if (!process.waitFor(10,TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("Windows không bảo vệ được thông tin đăng nhập.");
            }
            try (var in = process.getInputStream()) {
                byte[] output = in.readAllBytes();
                try { return Base64.getDecoder().decode(output); }
                finally { Arrays.fill(output,(byte) 0); }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Đã gián đoạn khi lưu thông tin đăng nhập.",ex);
        } finally {
            Arrays.fill(encoded,(byte) 0);
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}