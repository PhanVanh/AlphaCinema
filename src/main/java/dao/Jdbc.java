package dao;

import config.DBConnection;
import model.Row;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

// Tập trung việc kết nối SQL Server, chạy câu SQL có tham số và quản lý giao dịch.
public final class Jdbc {
    // Tên khóa ứng dụng dùng chung cho các giao dịch cần thực hiện lần lượt, như bán vé và hủy hóa đơn.
    public static final String WRITE_LOCK = "CineDesk-operations-v1";
    private static final int BUSINESS_VERSION = 18;
    private final DBConnection connection;

    public Jdbc(DBConnection connection) { this.connection = connection; }

    // Tạo cơ sở dữ liệu và các bảng khi cài mới, hoặc cập nhật cấu trúc còn thiếu ở bản cũ.
    public void initialize() throws Exception {
        Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        initializeSchema();
        try (Connection connection = this.connection.connect(this.connection.config().database())) {
            if (hasBusinessVersion(connection)) return;
        }
        String script;
        try (InputStream in = Jdbc.class.getResourceAsStream("/business.sql")) {
            if (in == null) throw new IllegalStateException("Thiếu business.sql.");
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        tx(c -> {
            lock(c, WRITE_LOCK);
            if (!hasBusinessVersion(c)) {
                try (Statement ddl = c.createStatement()) {
                    for (String batch : script.split("(?im)^GO[ \\t]*\\r?$")) {
                        if (!batch.isBlank()) ddl.execute(batch);
                    }
                }
            }
            return null;
        });
    }

    private static boolean hasBusinessVersion(Connection connection) throws SQLException {
        return !rows(connection,"SELECT OBJECT_ID(N'dbo.cd_api_BusinessVersion', N'P') AS id").get(0).missing("id")
            && call(connection,"BusinessVersion").get(0).get(0).i("version") == BUSINESS_VERSION;
    }

    private void initializeSchema() throws Exception {
        try (Connection c = connection.connect(connection.config().database())) {
            Row schemaState = rows(c, """
                SELECT OBJECT_ID(N'dbo.cd_settings', N'U') AS schema_id,
                       COL_LENGTH(N'dbo.cd_movie', N'cast_names') AS cast_bytes,
                       COL_LENGTH(N'dbo.cd_order', N'cancelled_at') AS cancelled_bytes,
                       OBJECT_ID(N'dbo.cd_banner',N'U') AS banner_id,
                       COL_LENGTH(N'dbo.cd_account',N'staff') AS staff_bytes,
                       COL_LENGTH(N'dbo.cd_account',N'deleted_at') AS deleted_bytes,
                       COL_LENGTH(N'dbo.cd_settings',N'cashier_seeded') AS legacy_cashier_seed_bytes,
                       COL_LENGTH(N'dbo.cd_show',N'booking_override') AS booking_override_bytes,
                       INDEXPROPERTY(OBJECT_ID(N'dbo.cd_account'),N'cd_single_admin',N'IndexID') AS single_admin_index
                """).get(0);
            if (!schemaState.missing("schema_id")) {
                // Đọc metadata trước để chỉ chạy các lệnh nâng cấp còn cần thiết.
                boolean needsCastMigration = !schemaState.missing("cast_bytes")
                        && schemaState.i("cast_bytes") > 0 && schemaState.i("cast_bytes") < 8000;
                if (needsCastMigration || schemaState.missing("cancelled_bytes") || schemaState.missing("banner_id")
                        || schemaState.missing("staff_bytes") || !schemaState.missing("single_admin_index")
                        || schemaState.missing("deleted_bytes") || !schemaState.missing("legacy_cashier_seed_bytes")
                        || schemaState.missing("booking_override_bytes")) {
                    tx(txConnection -> {
                        lock(txConnection, WRITE_LOCK);
                        try (Statement ddl = txConnection.createStatement()) {
                            ddl.execute("""
                                IF COL_LENGTH(N'dbo.cd_movie', N'cast_names') BETWEEN 1 AND 7999
                                    ALTER TABLE dbo.cd_movie ALTER COLUMN cast_names nvarchar(4000) NOT NULL;
                                IF COL_LENGTH(N'dbo.cd_order',N'cancelled_at') IS NULL
                                    ALTER TABLE dbo.cd_order ADD cancelled_at datetime2(0) NULL;
                                IF COL_LENGTH(N'dbo.cd_account',N'staff') IS NULL
                                    ALTER TABLE dbo.cd_account ADD
                                        staff bit NOT NULL CONSTRAINT cd_account_staff_default DEFAULT 0,
                                        CONSTRAINT cd_account_roles CHECK (admin=0 OR staff=0);
                                IF INDEXPROPERTY(OBJECT_ID(N'dbo.cd_account'),N'cd_single_admin',N'IndexID') IS NOT NULL
                                    DROP INDEX cd_single_admin ON dbo.cd_account;
                                IF COL_LENGTH(N'dbo.cd_account',N'deleted_at') IS NULL
                                    ALTER TABLE dbo.cd_account ADD deleted_at datetime2(0) NULL;
                                IF COL_LENGTH(N'dbo.cd_settings',N'cashier_seeded') IS NOT NULL
                                BEGIN
                                    IF OBJECT_ID(N'dbo.cd_settings_cashier_seeded_default',N'D') IS NOT NULL
                                        ALTER TABLE dbo.cd_settings DROP CONSTRAINT cd_settings_cashier_seeded_default;
                                    ALTER TABLE dbo.cd_settings DROP COLUMN cashier_seeded;
                                END;
                                IF COL_LENGTH(N'dbo.cd_show',N'booking_override') IS NULL
                                    ALTER TABLE dbo.cd_show ADD booking_override bit NOT NULL
                                        CONSTRAINT cd_show_booking_override_default DEFAULT 0;
                                IF OBJECT_ID(N'dbo.cd_banner',N'U') IS NULL
                                BEGIN
                                    CREATE TABLE dbo.cd_banner (
                                        id int IDENTITY PRIMARY KEY,
                                        name nvarchar(260) NOT NULL,
                                        image_data varbinary(max) NOT NULL
                                    );
                                END;
                                """);
                        }
                        return null;
                    });
                }
                return;
            }
        } catch (SQLException ex) {
            if (ex.getErrorCode() != 4060) throw ex;
            try (Connection c = connection.connect("master")) {
                if (rows(c, "SELECT DB_ID(?) id", connection.config().database()).get(0).missing("id")) {
                    update(c, "CREATE DATABASE [" + connection.config().database() + "]");
                }
            }
        }
        // Nạp script tạo bảng được đóng gói cùng chương trình cho lần tạo cơ sở dữ liệu đầu tiên.
        String schema;
        try (InputStream in = Jdbc.class.getResourceAsStream("/schema.sql")) {
            if (in == null) throw new IllegalStateException("Thiếu schema.sql.");
            schema = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        tx(c -> {
            try (Statement s = c.createStatement()) { s.execute(schema); }
            return null;
        });
    }

    public interface Work<T> { T run(Connection c) throws Exception; }

    // Chạy cả nhóm thao tác trên cùng kết nối và hoàn tác toàn bộ nếu có lỗi.
    public <T> T tx(Work<T> work) throws Exception {
        try (Connection c = connection.connect(connection.config().database())) {
            c.setAutoCommit(false);
            try {
                // An application lock may be requested before the first table access.
                // Start exactly one transaction even in JDBC implicit transaction mode.
                try (Statement begin = c.createStatement()) {
                    begin.execute("""
                        SET IMPLICIT_TRANSACTIONS OFF;
                        BEGIN TRANSACTION;
                        SET IMPLICIT_TRANSACTIONS ON;
                        """);
                }
                T result = work.run(c);
                c.commit();
                return result;
            } catch (Exception ex) {
                try { c.rollback(); } catch (SQLException suppressed) { ex.addSuppressed(suppressed); }
                throw ex;
            }
        }
    }

    // Mở kết nối cho một truy vấn độc lập, rồi trả về danh sách dòng dữ liệu.
    public List<Row> query(String sql, Object... params) throws SQLException {
        try (Connection c = connection.connect(connection.config().database())) { return rows(c, sql, params); }
    }

    // Thực thi một lệnh ghi độc lập và trả về số dòng bị tác động.
    public int exec(String sql, Object... params) throws SQLException {
        try (Connection c = connection.connect(connection.config().database())) { return update(c, sql, params); }
    }

    // Giữ khóa SQL Server đến khi giao dịch được lưu hoặc hoàn tác.
    public static void lock(Connection c, String name) throws SQLException {
        List<Row> result = rows(c, """
            SET NOCOUNT ON;
            DECLARE @result int;
            EXEC @result=sys.sp_getapplock @Resource=?, @LockMode=N'Exclusive',
                @LockOwner=N'Transaction', @LockTimeout=10000;
            SELECT @result AS result;
            """, name);
        if (result.get(0).i("result") < 0) throw new SQLException("Dữ liệu đang được cập nhật. Hãy thử lại.");
    }

    // Truyền giá trị vào các dấu ? để tách dữ liệu nhập khỏi câu lệnh SQL.
    private static void bind(PreparedStatement s, Object[] params) throws SQLException {
        for (int p = 0; p < params.length; p++) {
            Object value = params[p];
            int i = p + 1;
            if (value instanceof LocalDate d) s.setDate(i, java.sql.Date.valueOf(d));
            else if (value instanceof LocalDateTime t) s.setObject(i, t, Types.TIMESTAMP);
            else if (value instanceof byte[] bytes) s.setBytes(i, bytes);
            else if (value instanceof JDBCType type) s.setNull(i, type.getVendorTypeNumber());
            else if (value == null) s.setNull(i, Types.NULL);
            else s.setObject(i, value);
        }
    }

    // Đọc kết quả SELECT thành các đối tượng Row, tra cứu được theo tên cột.
    public static List<Row> rows(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            bind(s, params);
            try (ResultSet rs = s.executeQuery()) {
                return readRows(rs);
            }
        }
    }

    private static List<Row> readRows(ResultSet rs) throws SQLException {
        List<Row> result = new ArrayList<>();
        ResultSetMetaData columns = rs.getMetaData();
        while (rs.next()) {
            Map<String,Object> values = new HashMap<>();
            for (int i = 1; i <= columns.getColumnCount(); i++) {
                values.put(columns.getColumnLabel(i).toLowerCase(Locale.ROOT),rs.getObject(i));
            }
            result.add(new Row(values));
        }
        return result;
    }

    public List<List<Row>> call(String procedure, Object... params) throws SQLException {
        try (Connection c = connection.connect(connection.config().database())) {
            return call(c,procedure,params);
        }
    }

    public static List<List<Row>> call(Connection c, String procedure, Object... params) throws SQLException {
        if (!procedure.matches("[A-Za-z][A-Za-z0-9]*")) throw new IllegalArgumentException("Tên thủ tục không hợp lệ.");
        String placeholders = String.join(",",Collections.nCopies(params.length,"?"));
        try (CallableStatement statement = c.prepareCall("{call dbo.cd_api_" + procedure + "(" + placeholders + ")}")) {
            bind(statement,params);
            List<List<Row>> result = new ArrayList<>();
            boolean hasRows = statement.execute();
            while (hasRows || statement.getUpdateCount() != -1) {
                if (hasRows) {
                    try (ResultSet rs = statement.getResultSet()) { result.add(readRows(rs)); }
                }
                hasRows = statement.getMoreResults();
            }
            return result;
        } catch (SQLException ex) {
            if (ex.getErrorCode() >= 50010 && ex.getErrorCode() <= 50012) {
                throw new IllegalArgumentException(ex.getMessage(),ex);
            }
            throw ex;
        }
    }

    // Thực thi lệnh ghi trên kết nối được truyền vào và trả số dòng bị tác động.
    public static int update(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            bind(s, params);
            return s.executeUpdate();
        }
    }

    // Thêm bản ghi và lấy mã do SQL Server tự sinh, ví dụ mã hóa đơn mới.
    public static int insert(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(s, params);
            s.executeUpdate();
            try (ResultSet rs = s.getGeneratedKeys()) {
                if (!rs.next()) throw new SQLException("Không nhận được mã đơn hàng.");
                return rs.getInt(1);
            }
        }
    }


}

