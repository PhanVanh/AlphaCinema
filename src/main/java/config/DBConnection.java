package config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public final class DBConnection {
    private static final String SERVER = "localhost:1433";
    private static final String DATABASE = "CineDesk";
    private static final String USER = "sa";
    private static final String PASSWORD = "23032006"; // Điền mật khẩu SQL Server giữa hai dấu ngoặc kép

    public static Config startupConfig() {
        return new Config(SERVER, DATABASE, USER, PASSWORD, false, true);
    }

    public record Config(String server, String database, String user, String password, boolean windows, boolean localTrust) {
        public Config {
            if (server.isBlank() || !server.matches("[A-Za-z0-9._-]+(\\\\[A-Za-z0-9_-]+)?(:[0-9]{1,5})?"))
                throw new IllegalArgumentException("Nhập máy chủ dạng localhost:1433 hoặc MAYCHU\\INSTANCE.");
            if (!database.matches("[A-Za-z][A-Za-z0-9_]{0,79}"))
                throw new IllegalArgumentException("Tên cơ sở dữ liệu phải bắt đầu bằng chữ ASCII và chỉ gồm chữ ASCII, số và dấu gạch dưới.");
            if (!windows && user.isBlank()) throw new IllegalArgumentException("Nhập tên đăng nhập SQL Server.");
        }
    }
    private final Config config;
    public Config config() { return config; }
    public DBConnection(Config config) { this.config = config; }

    public Connection connect(String database) throws SQLException {
        Properties props = new Properties();
        props.setProperty("databaseName", database);
        props.setProperty("loginTimeout", "5");
        props.setProperty("socketTimeout", "15000");
        props.setProperty("encrypt", "true");
        props.setProperty("trustServerCertificate", Boolean.toString(config.localTrust()));
        if (config.windows()) props.setProperty("integratedSecurity", "true");
        else {
            props.setProperty("user", config.user());
            props.setProperty("password", config.password());
        }
        return DriverManager.getConnection("jdbc:sqlserver://" + config.server(), props);
    }

}

