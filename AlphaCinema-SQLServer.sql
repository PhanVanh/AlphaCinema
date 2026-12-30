-- CineDesk | Khởi tạo cơ sở dữ liệu trong SSMS
-- File gồm cấu trúc bảng, cập nhật cơ sở dữ liệu cũ và các thủ tục nghiệp vụ của Alpha Cinema.
-- PK là khóa chính, FK là khóa ngoại, UNIQUE chặn trùng và CHECK kiểm tra điều kiện dữ liệu.
-- SQL Server chạy các câu lệnh; các dòng bắt đầu bằng -- chỉ giải thích cách hoạt động.
-- Chạy tại master để kiểm tra và tạo cơ sở dữ liệu CineDesk nếu cần.
USE [master];
GO

-- Kiểm tra theo tên để có thể chạy lại script trên cùng SQL Server.
IF DB_ID(N'CineDesk') IS NULL
BEGIN
    CREATE DATABASE [CineDesk];
END;
GO

-- Chuyển sang CineDesk. GO là dấu phân cách lô lệnh do SSMS xử lý.
USE [CineDesk];
GO

-- Kiểm tra lô lệnh đang chạy đúng cơ sở dữ liệu trước khi cài đặt.
IF DB_NAME() <> N'CineDesk'
    THROW 50002, N'Chưa kết nối được tới CineDesk.', 1;

-- Gom cập nhật cấu trúc vào một giao dịch. Nếu lỗi, phần CATCH hoàn tác và trả lại lỗi gốc.
SET XACT_ABORT ON;
BEGIN TRY
    BEGIN TRANSACTION;
    -- Khóa theo tên để hai phiên cài đặt không cùng sửa cấu trúc.
    DECLARE @lock int;
    EXEC @lock = sys.sp_getapplock @Resource=N'CineDesk-schema-v1', @LockMode=N'Exclusive', @LockOwner=N'Transaction', @LockTimeout=10000;
    IF @lock < 0 THROW 50001, N'Không thể khóa cơ sở dữ liệu để cài đặt.', 1;
    -- Tạo các bảng và dữ liệu nền khi cài mới.
    IF OBJECT_ID(N'dbo.cd_settings', N'U') IS NULL
    BEGIN
        -- Tài khoản chứa thông tin đăng nhập, giá trị băm mật khẩu và quyền. deleted_at dùng để đánh dấu xóa.
        CREATE TABLE dbo.cd_account (
            id int IDENTITY PRIMARY KEY, name nvarchar(120) NOT NULL,
            username nvarchar(60) COLLATE Latin1_General_100_CI_AS NOT NULL UNIQUE,
            password_hash varchar(200) NOT NULL, email nvarchar(254) NOT NULL,
            phone varchar(25) NOT NULL, admin bit NOT NULL DEFAULT 0,
            staff bit NOT NULL CONSTRAINT cd_account_staff_default DEFAULT 0,
            deleted_at datetime2(0) NULL,
            CONSTRAINT cd_account_roles CHECK (admin=0 OR staff=0)
        );

        -- Thông tin phim, trạng thái phát hành và ảnh poster. CHECK giới hạn phân loại độ tuổi, thời lượng và trạng thái.
        CREATE TABLE dbo.cd_movie (
            id int IDENTITY PRIMARY KEY, title nvarchar(200) NOT NULL, synopsis nvarchar(max) NOT NULL,
            director nvarchar(150) NOT NULL, cast_names nvarchar(4000) NOT NULL,
            genres nvarchar(350) NOT NULL, rating varchar(3) NOT NULL CHECK (rating IN ('P','K','T13','T16','T18')),
            minutes int NOT NULL CHECK (minutes BETWEEN 1 AND 1005),
            language nvarchar(90) NOT NULL, release_date date NOT NULL, trailer nvarchar(1000) NOT NULL,
            poster varbinary(max) NULL, status varchar(10) NOT NULL DEFAULT 'UPCOMING'
                CHECK (status IN ('UPCOMING','NOW','PRESALE'))
        );

        -- Danh mục 5 phòng chiếu dùng để liên kết với lịch chiếu.
        CREATE TABLE dbo.cd_room (id int PRIMARY KEY CHECK (id BETWEEN 1 AND 5));
        INSERT INTO dbo.cd_room(id) VALUES (1),(2),(3),(4),(5);
        -- Sơ đồ ghế dùng chung cho các phòng. Mã ghế là khóa chính và mỗi ghế có một loại.
        CREATE TABLE dbo.cd_seat (
            code varchar(3) PRIMARY KEY, kind varchar(8) NOT NULL CHECK (kind IN ('STANDARD','VIP','PAIR'))
        );
        -- Sinh 68 mã ghế từ hàng A đến H. Hàng A–C là ghế thường, D–G là VIP, H có 5 ghế đôi.
        WITH rows(letter) AS (SELECT letter FROM (VALUES ('A'),('B'),('C'),('D'),('E'),('F'),('G'),('H')) r(letter)),
        cols(n) AS (SELECT n FROM (VALUES (1),(2),(3),(4),(5),(6),(7),(8),(9)) c(n))
        INSERT INTO dbo.cd_seat(code,kind)
        SELECT CONCAT(letter,n), CASE WHEN letter='H' THEN 'PAIR' WHEN letter BETWEEN 'D' AND 'G' THEN 'VIP' ELSE 'STANDARD' END
        FROM rows CROSS JOIN cols WHERE letter<>'H' OR n<=5;

        -- Mỗi suất liên kết một phim và một phòng. ends_at gồm cả thời gian dọn phòng.
        CREATE TABLE dbo.cd_show (
            id int IDENTITY PRIMARY KEY, movie_id int NOT NULL REFERENCES dbo.cd_movie(id),
            room_id int NOT NULL REFERENCES dbo.cd_room(id), starts_at datetime2(0) NOT NULL,
            ends_at datetime2(0) NOT NULL, locked bit NOT NULL DEFAULT 0,
            booking_override bit NOT NULL CONSTRAINT cd_show_booking_override_default DEFAULT 0,
            -- Giờ kết thúc phải sau giờ bắt đầu. Một phòng chỉ có một suất bắt đầu tại cùng thời điểm.
            CONSTRAINT cd_show_valid_times CHECK (ends_at > starts_at),
            CONSTRAINT cd_unique_room_start UNIQUE(room_id, starts_at)
        );
        -- Tạo chỉ mục để tìm lịch theo phim và giờ bắt đầu nhanh hơn.
        CREATE INDEX cd_show_movie ON dbo.cd_show(movie_id,starts_at);

        -- Lưu mã giảm duy nhất và mức giảm từ 10% đến 100%.
        CREATE TABLE dbo.cd_discount (
            code varchar(40) COLLATE Latin1_General_100_BIN2 PRIMARY KEY,
            discount_rate int NOT NULL CHECK (discount_rate BETWEEN 10 AND 100)
        );
        -- Danh mục đồ ăn, thức uống hoặc dịch vụ, kèm tồn kho và giá hiện tại.
        CREATE TABLE dbo.cd_product (
            id int IDENTITY PRIMARY KEY, name nvarchar(150) NOT NULL, description nvarchar(500) NOT NULL,
            stock int NOT NULL CHECK (stock>=0), price int NOT NULL CHECK (price BETWEEN 0 AND 100000000)
        );
        -- Lưu hóa đơn và các khoản tiền tại lúc thanh toán. cancelled_at có giá trị khi hóa đơn đã hủy.
        CREATE TABLE dbo.cd_order (
            id int IDENTITY PRIMARY KEY, account_id int NOT NULL REFERENCES dbo.cd_account(id),
            show_id int NOT NULL REFERENCES dbo.cd_show(id), paid_at datetime2(0) NOT NULL, cancelled_at datetime2(0) NULL,
            ticket_total bigint NOT NULL CHECK (ticket_total>=0), food_total bigint NOT NULL CHECK (food_total>=0),
            discount_code varchar(40) NULL, discount_percent int NOT NULL CHECK (discount_percent BETWEEN 0 AND 100),
            discount_amount bigint NOT NULL CHECK (discount_amount>=0), total bigint NOT NULL CHECK (total>=0),
            -- Khóa duy nhất để vé tham chiếu đúng cặp hóa đơn và suất. CHECK buộc các khoản tiền khớp với tổng.
            CONSTRAINT cd_order_show UNIQUE(id,show_id),
            CONSTRAINT cd_order_total CHECK (total=ticket_total+food_total-discount_amount)
        );
        -- Ghế đã bán. Khóa chính gồm suất và mã ghế để chặn bán trùng cùng một ghế trong một suất.
        CREATE TABLE dbo.cd_ticket (
            order_id int NOT NULL, show_id int NOT NULL, seat_code varchar(3) NOT NULL REFERENCES dbo.cd_seat(code),
            price int NOT NULL CHECK (price>=0),
            PRIMARY KEY(show_id,seat_code),
            FOREIGN KEY(order_id,show_id) REFERENCES dbo.cd_order(id,show_id)
        );
        -- Chi tiết món trên hóa đơn giữ tên, số lượng và giá lúc bán để tra cứu lịch sử.
        CREATE TABLE dbo.cd_order_product (
            order_id int NOT NULL REFERENCES dbo.cd_order(id), product_id int NOT NULL,
            name nvarchar(150) NOT NULL, quantity int NOT NULL CHECK (quantity>0),
            price int NOT NULL CHECK (price>=0), PRIMARY KEY(order_id,product_id)
        );
        -- Lưu tên và dữ liệu ảnh để chạy banner trong giao diện.
        CREATE TABLE dbo.cd_banner (
            id int IDENTITY PRIMARY KEY,
            name nvarchar(260) NOT NULL,
            image_data varbinary(max) NOT NULL
        );
        -- Bản ghi cài đặt chung có id=1, dùng để lưu ảnh QR thanh toán.
        CREATE TABLE dbo.cd_settings (
            id int PRIMARY KEY CHECK (id=1), qr_image varbinary(max) NULL
        );
        INSERT INTO dbo.cd_settings(id) VALUES (1);
    END;
    -- Nâng cấp cơ sở dữ liệu cũ khi cần. Mở rộng danh sách diễn viên lên 4.000 ký tự.
    IF COL_LENGTH(N'dbo.cd_movie', N'cast_names') BETWEEN 1 AND 7999
        ALTER TABLE dbo.cd_movie ALTER COLUMN cast_names nvarchar(4000) NOT NULL;
    -- Bổ sung thời điểm hủy cho hóa đơn của cơ sở dữ liệu cũ.
    IF COL_LENGTH(N'dbo.cd_order',N'cancelled_at') IS NULL
        ALTER TABLE dbo.cd_order ADD cancelled_at datetime2(0) NULL;
    -- Bổ sung bảng banner khi cơ sở dữ liệu cũ chưa có.
    IF OBJECT_ID(N'dbo.cd_banner',N'U') IS NULL
    BEGIN
        -- Lưu tên và dữ liệu ảnh để chạy banner trong giao diện.
        CREATE TABLE dbo.cd_banner (
            id int IDENTITY PRIMARY KEY,
            name nvarchar(260) NOT NULL,
            image_data varbinary(max) NOT NULL
        );
    END;
    -- Bổ sung quyền thu ngân và ràng buộc tài khoản không mang đồng thời hai vai trò.
    IF COL_LENGTH(N'dbo.cd_account',N'staff') IS NULL
        ALTER TABLE dbo.cd_account ADD
            staff bit NOT NULL CONSTRAINT cd_account_staff_default DEFAULT 0,
            CONSTRAINT cd_account_roles CHECK (admin=0 OR staff=0);
    -- Gỡ chỉ mục cũ từng giới hạn hệ thống chỉ có một quản lý.
    IF INDEXPROPERTY(OBJECT_ID(N'dbo.cd_account'),N'cd_single_admin',N'IndexID') IS NOT NULL
        DROP INDEX cd_single_admin ON dbo.cd_account;
    -- Bổ sung ngày đánh dấu xóa để ngừng tài khoản mà vẫn giữ lịch sử.
    IF COL_LENGTH(N'dbo.cd_account',N'deleted_at') IS NULL
        ALTER TABLE dbo.cd_account ADD deleted_at datetime2(0) NULL;
    -- Dọn cột đánh dấu khởi tạo thu ngân của phiên bản cũ. Bỏ DEFAULT trước khi bỏ cột.
    IF COL_LENGTH(N'dbo.cd_settings',N'cashier_seeded') IS NOT NULL
    BEGIN
        IF OBJECT_ID(N'dbo.cd_settings_cashier_seeded_default',N'D') IS NOT NULL
            ALTER TABLE dbo.cd_settings DROP CONSTRAINT cd_settings_cashier_seeded_default;
        ALTER TABLE dbo.cd_settings DROP COLUMN cashier_seeded;
    END;
    -- Bổ sung cờ cho phép quản lý mở bán lại suất đã tự khóa.
    IF COL_LENGTH(N'dbo.cd_show',N'booking_override') IS NULL
        ALTER TABLE dbo.cd_show ADD booking_override bit NOT NULL
            CONSTRAINT cd_show_booking_override_default DEFAULT 0;
    COMMIT TRANSACTION;
    PRINT N'CineDesk đã sẵn sàng.';
END TRY
BEGIN CATCH
    IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO

-- Các khối /* ... */ bên dưới là ví dụ tham khảo trong tài liệu cũ. Nghiệp vụ đang chạy nằm ở các thủ tục cd_api_ phía sau.
-- Alpha Cinema kiểm tra khi lưu lịch: các suất cùng phim hoặc cùng phòng không được chồng giờ.
-- Hai phim khác nhau có thể chiếu cùng giờ ở hai phòng khác nhau. ends_at gồm thời gian dọn phòng.
-- Có thể dùng truy vấn dưới đây để rà soát các suất chồng giờ đã có.
-- Chạy riêng truy vấn trong cơ sở dữ liệu CineDesk khi cần kiểm tra.
/*
SELECT a.id AS suat_1, a.movie_id AS phim_1, a.room_id AS phong_1, a.starts_at AS bat_dau_1, a.ends_at AS ket_thuc_1,
       b.id AS suat_2, b.movie_id AS phim_2, b.room_id AS phong_2, b.starts_at AS bat_dau_2, b.ends_at AS ket_thuc_2
FROM dbo.cd_show a
JOIN dbo.cd_show b ON a.id < b.id
    AND (a.movie_id = b.movie_id OR a.room_id = b.room_id)
    AND a.starts_at < b.ends_at AND a.ends_at > b.starts_at
ORDER BY a.starts_at, b.starts_at;
*/
-- Quyền thu ngân trong Alpha Cinema: xem mã giảm giá, xem dịch vụ và sửa số lượng tồn.
-- Khi lưu số lượng, ứng dụng kiểm tra quyền theo cd_account.staff và dùng truy vấn tham số sau:
/*
UPDATE dbo.cd_product
SET stock = @so_luong_moi
WHERE id = @id_mon AND stock = @so_luong_da_doc;
*/
-- Quản trị viên có thể xem danh sách tài khoản. Truy vấn trong ứng dụng:
 /*
SELECT a.id, a.name, a.username, a.email, a.phone, a.admin, a.staff
FROM dbo.cd_account a
WHERE a.deleted_at IS NULL
  AND EXISTS (SELECT 1 FROM dbo.cd_account viewer WHERE viewer.id = @id_quan_tri AND viewer.admin = 1 AND viewer.deleted_at IS NULL)
ORDER BY a.admin DESC, a.staff DESC, a.username;
*/

-- Truy vấn xem hóa đơn kèm tên phim và lọc theo thời điểm thanh toán.
/*
DECLARE @ten_phim nvarchar(200)=N'', @ngay date=NULL, @gio int=-1, @phut int=-1;
SELECT TOP (500) o.id, m.title, o.paid_at, o.ticket_total, o.food_total,
               o.discount_amount, o.total, o.cancelled_at
        FROM dbo.cd_order o
        JOIN dbo.cd_show s ON s.id=o.show_id
        JOIN dbo.cd_movie m ON m.id=s.movie_id
        WHERE (@ten_phim = N'' OR CHARINDEX(@ten_phim,m.title COLLATE Latin1_General_100_CI_AI) > 0)
          AND (@ngay IS NULL OR CAST(o.paid_at AS date)=@ngay)
          AND (@gio < 0 OR DATEPART(hour,o.paid_at)=@gio)
          AND (@phut < 0 OR DATEPART(minute,o.paid_at)=@phut)
        ORDER BY o.id DESC;
*/

-- Cập nhật thông tin phim bằng câu lệnh tham số trong Alpha Cinema.
-- Ứng dụng kiểm tra quyền quản trị và chặn đổi thời lượng khi phim đã có suất.
/*
UPDATE dbo.cd_movie
SET title=@ten_phim, synopsis=@noi_dung, director=@dao_dien, cast_names=@dien_vien,
    genres=@the_loai, rating=@do_tuoi, minutes=@thoi_luong, language=@ngon_ngu,
    release_date=@khoi_chieu, trailer=@trailer, poster=@poster
WHERE id=@id_phim;
*/

-- Alpha Cinema hủy một hóa đơn trong giao dịch, sau khi xác minh quản trị viên.
-- Truy vấn dùng chung cho thao tác Hủy vé và Hủy hóa đơn.
/*
UPDATE dbo.cd_order SET cancelled_at=SYSDATETIME() WHERE id=@id_hoa_don AND cancelled_at IS NULL;
IF @@ROWCOUNT <> 1 THROW 50003, N'Hóa đơn đã hủy hoặc không còn tồn tại.', 1;
UPDATE p SET p.stock=p.stock+i.quantity
FROM dbo.cd_product p JOIN dbo.cd_order_product i ON i.product_id=p.id
WHERE i.order_id=@id_hoa_don;
DELETE FROM dbo.cd_ticket WHERE order_id=@id_hoa_don;
*/

-- Alpha Cinema tự khóa đặt vé từ 10 phút sau giờ bắt đầu.
-- booking_override=1 cho phép mở bán lại. locked=1 khóa đặt vé.

-- Lưu bản nháp theo tài khoản để tiếp tục nhập phim ở lần làm việc sau.
-- Mỗi tài khoản có tối đa một bản nháp; khóa ngoại liên kết với cd_account.
IF OBJECT_ID(N'dbo.cd_movie_draft',N'U') IS NULL
BEGIN
    CREATE TABLE dbo.cd_movie_draft (
        account_id int PRIMARY KEY REFERENCES dbo.cd_account(id),
        draft_data varbinary(max) NOT NULL
    );
END;
GO

-- ===== Bản nháp khi nhập thông tin phim =====
-- Đọc bản nháp nhập phim của quản trị viên đang thao tác theo mã tài khoản.
CREATE OR ALTER PROCEDURE dbo.cd_api_MovieDraft @actor int
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    SELECT draft_data FROM dbo.cd_movie_draft WHERE account_id=@actor;
END;
GO

-- Thêm hoặc cập nhật bản nháp phim theo tài khoản. Truyền NULL để xóa bản nháp.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveMovieDraft @actor int, @data varbinary(max)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF @data IS NULL
            DELETE dbo.cd_movie_draft WHERE account_id=@actor;
        ELSE
        BEGIN
            UPDATE dbo.cd_movie_draft SET draft_data=@data WHERE account_id=@actor;
            IF @@ROWCOUNT=0 INSERT dbo.cd_movie_draft(account_id,draft_data) VALUES(@actor,@data);
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Các Stored Procedure và hàm nghiệp vụ của Alpha Cinema.
-- ===== Khóa giao dịch, đăng nhập và quản lý tài khoản =====
-- Lấy khóa ứng dụng trong giao dịch để tuần tự hóa các thao tác cập nhật có thể xung đột.
CREATE OR ALTER PROCEDURE dbo.cd_api_WriteLock
AS
BEGIN
    SET NOCOUNT ON;
    DECLARE @result int;
    EXEC @result=sys.sp_getapplock @Resource=N'CineDesk-operations-v1', @LockMode=N'Exclusive',
        @LockOwner=N'Transaction', @LockTimeout=10000;
    IF @result < 0 THROW 50010,N'Dữ liệu đang được cập nhật. Hãy thử lại.',1;
END;
GO

-- Kiểm tra mã người thao tác thuộc tài khoản quản lý đang hoạt động. Báo lỗi nếu thiếu quyền.
CREATE OR ALTER PROCEDURE dbo.cd_api_RequireAdmin
    @actor int
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT EXISTS (SELECT 1 FROM dbo.cd_account WHERE id=@actor AND admin=1 AND deleted_at IS NULL)
        THROW 50011,N'Chỉ quản trị viên đang hoạt động mới được thực hiện thao tác này.',1;
END;
GO

-- Trả về cờ cho ứng dụng biết cơ sở dữ liệu có cần khởi tạo tài khoản quản lý hay không.
CREATE OR ALTER PROCEDURE dbo.cd_api_NeedsAdmin
AS
BEGIN
    SET NOCOUNT ON;
    SELECT CAST(CASE WHEN EXISTS (SELECT 1 FROM dbo.cd_account WHERE admin=1 AND deleted_at IS NULL)
        THEN 0 ELSE 1 END AS bit) AS needed;
END;
GO

-- Tạo tài khoản admin khi chưa có quản lý hoạt động. Nhận giá trị băm mật khẩu từ Java.
CREATE OR ALTER PROCEDURE dbo.cd_api_EnsureAdmin
    @hash varchar(200)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        IF NOT EXISTS (SELECT 1 FROM dbo.cd_account WHERE admin=1 AND deleted_at IS NULL)
        BEGIN
            IF EXISTS (SELECT 1 FROM dbo.cd_account WHERE username=N'admin')
                THROW 50012,N'Tên admin đã được sử dụng.',1;
            INSERT dbo.cd_account(name,username,password_hash,email,phone,admin)
            VALUES(N'Quản trị viên', N'admin', @hash, N'', '', 1);
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Tìm tài khoản đang hoạt động theo tên đăng nhập. Java xác minh mật khẩu bằng giá trị băm nhận được.
CREATE OR ALTER PROCEDURE dbo.cd_api_LoginAccount
    @username nvarchar(4000)
AS
BEGIN
    SET NOCOUNT ON;
    SELECT id,name,username,password_hash,admin,staff
    FROM dbo.cd_account WHERE username=@username AND deleted_at IS NULL;
END;
GO

-- Đọc giá trị băm hiện tại của tài khoản đang hoạt động để xác minh trước khi đổi mật khẩu.
CREATE OR ALTER PROCEDURE dbo.cd_api_PasswordHash
    @id int
AS
BEGIN
    SET NOCOUNT ON;
    SELECT password_hash FROM dbo.cd_account WHERE id=@id AND deleted_at IS NULL;
END;
GO

-- Lưu giá trị băm mới nếu giá trị cũ vẫn khớp, tránh ghi đè khi mật khẩu vừa được thay đổi.
CREATE OR ALTER PROCEDURE dbo.cd_api_ChangePassword
    @id int, @previous varchar(200), @hash varchar(200)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        UPDATE dbo.cd_account SET password_hash=@hash
        WHERE id=@id AND password_hash COLLATE Latin1_General_100_BIN2=@previous AND deleted_at IS NULL;
        IF @@ROWCOUNT <> 1 THROW 50012,N'Mật khẩu đã thay đổi. Hãy thử lại.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Liệt kê họ tên, tên đăng nhập, email, số điện thoại và vai trò của các tài khoản đang hoạt động.
CREATE OR ALTER PROCEDURE dbo.cd_api_Accounts
    @actor int
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    SELECT id,name,username,email,phone,admin,staff FROM dbo.cd_account
    WHERE deleted_at IS NULL ORDER BY admin DESC,staff DESC,username;
END;
GO

-- Kiểm tra thông tin và tên đăng nhập trùng. Thêm tài khoản khi @id là NULL, hoặc sửa tài khoản theo @id.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveAccount
    @actor int, @id int, @name nvarchar(max), @username nvarchar(max), @email nvarchar(max),
    @phone varchar(max), @admin bit, @hash varchar(200) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF NULLIF(TRIM(@name),N'') IS NULL OR NULLIF(TRIM(@username),N'') IS NULL
            OR DATALENGTH(@name)>240 OR DATALENGTH(@username)>120
            THROW 50012,N'Điền họ tên và tên đăng nhập hợp lệ.',1;
        IF DATALENGTH(@email)>508 OR (@id IS NULL AND @email=N'')
            OR (@email<>N'' AND (@email NOT LIKE N'%_@_%._%' OR @email LIKE N'% %'
                OR LEN(@email)-LEN(REPLACE(@email,N'@',N''))<>1))
            THROW 50012,N'Email không hợp lệ.',1;
        DECLARE @digits varchar(max)=CASE WHEN LEFT(@phone,1)='+' THEN SUBSTRING(@phone,2,25) ELSE @phone END;
        IF DATALENGTH(@phone)>25 OR (@id IS NULL AND @phone='')
            OR (@phone<>'' AND (LEN(@digits) NOT BETWEEN 7 AND 24 OR @digits NOT LIKE '[0-9]%'
                OR @digits COLLATE Latin1_General_100_BIN2 LIKE '%[^0-9 .-]%'))
            THROW 50012,N'Số điện thoại không hợp lệ.',1;
        IF @id=@actor AND @admin=0 THROW 50012,N'Bạn không thể bỏ quyền quản lý của tài khoản đang đăng nhập.',1;
        IF EXISTS (SELECT 1 FROM dbo.cd_account WHERE username=@username AND (@id IS NULL OR id<>@id))
            THROW 50012,N'Tên đăng nhập đã được sử dụng.',1;
        IF @id IS NULL
            INSERT dbo.cd_account(name,username,password_hash,email,phone,admin,staff)
            VALUES(@name,@username,@hash,@email,@phone,@admin,1-@admin);
        ELSE
        BEGIN
            UPDATE dbo.cd_account SET name=@name,username=@username,email=@email,phone=@phone,admin=@admin,staff=1-@admin
            WHERE id=@id AND deleted_at IS NULL AND (admin=1 OR staff=1);
            IF @@ROWCOUNT <> 1 THROW 50012,N'Chỉ được sửa chức vụ của tài khoản nhân viên đang hoạt động.',1;
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Cho phép quản lý đặt lại mật khẩu của tài khoản đang hoạt động bằng giá trị băm mới.
CREATE OR ALTER PROCEDURE dbo.cd_api_ResetPassword
    @actor int, @id int, @hash varchar(200)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        UPDATE dbo.cd_account SET password_hash=@hash WHERE id=@id AND deleted_at IS NULL;
        IF @@ROWCOUNT <> 1 THROW 50012,N'Tài khoản không còn hoạt động.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Đánh dấu xóa tài khoản để chặn đăng nhập và giữ liên kết với các hóa đơn đã phát sinh.
CREATE OR ALTER PROCEDURE dbo.cd_api_DeleteAccount
    @actor int, @id int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF @actor=@id THROW 50012,N'Bạn không thể xóa tài khoản đang đăng nhập.',1;
        UPDATE dbo.cd_account SET deleted_at=SYSDATETIME() WHERE id=@id AND deleted_at IS NULL;
        IF @@ROWCOUNT <> 1 THROW 50012,N'Tài khoản không còn hoạt động.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- ===== Banner và ảnh QR thanh toán =====
-- Đọc danh sách banner theo thứ tự thêm để giao diện lần lượt hiển thị.
CREATE OR ALTER PROCEDURE dbo.cd_api_Banners
AS
BEGIN
    SET NOCOUNT ON;
    SELECT id,name,image_data FROM dbo.cd_banner ORDER BY id;
END;
GO

-- Lưu tên và dữ liệu ảnh banner sau khi kiểm tra quyền quản lý.
CREATE OR ALTER PROCEDURE dbo.cd_api_AddBanner
    @actor int, @name nvarchar(260), @image varbinary(max)
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    INSERT dbo.cd_banner(name,image_data) VALUES(@name,@image);
END;
GO

-- Xóa banner đã chọn sau khi kiểm tra quyền quản lý.
CREATE OR ALTER PROCEDURE dbo.cd_api_DeleteBanner
    @actor int, @id int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        DELETE dbo.cd_banner WHERE id=@id;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Đọc ảnh QR. Với khoản phải trả lớn hơn 0, báo lỗi nếu quản lý chưa cài ảnh.
CREATE OR ALTER PROCEDURE dbo.cd_api_GetQr
    @paymentTotal bigint = 0
AS
BEGIN
    SET NOCOUNT ON;
    IF @paymentTotal>0 AND NOT EXISTS (SELECT 1 FROM dbo.cd_settings WHERE id=1 AND qr_image IS NOT NULL)
        THROW 50012,N'Quản trị viên cần tải ảnh QR thanh toán trong Tính năng khác.',1;
    SELECT qr_image FROM dbo.cd_settings WHERE id=1;
END;
GO

-- Lưu hoặc thay ảnh QR thanh toán trong bản ghi cài đặt chung.
CREATE OR ALTER PROCEDURE dbo.cd_api_SetQr
    @actor int, @image varbinary(max)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        UPDATE dbo.cd_settings SET qr_image=@image WHERE id=1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- ===== Danh mục phim và trạng thái phát hành =====
-- Lấy danh sách phim theo trạng thái sắp chiếu, đang chiếu hoặc có thể đặt trước.
CREATE OR ALTER PROCEDURE dbo.cd_api_Movies
    @status varchar(10)
AS
BEGIN
    SET NOCOUNT ON;
    SELECT m.*, CAST(CASE WHEN EXISTS (SELECT 1 FROM dbo.cd_show s WHERE s.movie_id=m.id)
        THEN 1 ELSE 0 END AS bit) AS scheduled
    FROM dbo.cd_movie m WHERE m.status=@status ORDER BY m.id DESC;
END;
GO

-- Đọc đầy đủ thông tin của một phim để mở cửa sổ chi tiết hoặc chỉnh sửa.
CREATE OR ALTER PROCEDURE dbo.cd_api_Movie
    @id int
AS
BEGIN
    SET NOCOUNT ON;
    SELECT * FROM dbo.cd_movie WHERE id=@id;
    IF @@ROWCOUNT=0 THROW 50012,N'Phim không còn trong danh sách.',1;
END;
GO

-- Kiểm tra dữ liệu và lưu phim. Phim đã có suất chiếu cần bỏ các suất trước khi đổi thời lượng.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveMovie
    @actor int, @id int, @title nvarchar(200), @synopsis nvarchar(max), @director nvarchar(150),
    @cast nvarchar(4000), @genres nvarchar(350), @rating varchar(3), @minutes int,
    @language nvarchar(90), @release date, @trailer nvarchar(1000), @poster varbinary(max)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF @minutes NOT BETWEEN 1 AND 1005 THROW 50012,N'Thời lượng phim không hợp lệ.',1;
        IF NULLIF(TRIM(@title),N'') IS NULL OR NULLIF(TRIM(@synopsis),N'') IS NULL
            OR NULLIF(TRIM(@director),N'') IS NULL OR NULLIF(TRIM(@cast),N'') IS NULL
            OR NULLIF(TRIM(@genres),N'') IS NULL OR NULLIF(TRIM(@language),N'') IS NULL
            THROW 50012,N'Điền đầy đủ các thông tin bắt buộc của phim.',1;
        IF @trailer<>N'' AND @trailer NOT LIKE N'http://_%' AND @trailer NOT LIKE N'https://_%'
            THROW 50012,N'Link trailer phải là URL HTTP hoặc HTTPS.',1;
        IF @id IS NULL
        BEGIN
            INSERT dbo.cd_movie(title,synopsis,director,cast_names,genres,rating,minutes,language,release_date,trailer,poster)
            VALUES(@title,@synopsis,@director,@cast,@genres,@rating,@minutes,@language,@release,@trailer,@poster);
            DELETE dbo.cd_movie_draft WHERE account_id=@actor;
        END
        ELSE
        BEGIN
            IF EXISTS (SELECT 1 FROM dbo.cd_movie WHERE id=@id AND minutes<>@minutes)
                AND EXISTS (SELECT 1 FROM dbo.cd_show WHERE movie_id=@id)
                THROW 50012,N'Phim đã có suất chiếu. Hãy bỏ các suất chiếu trước khi đổi thời lượng.',1;
            UPDATE dbo.cd_movie SET title=@title,synopsis=@synopsis,director=@director,cast_names=@cast,
                genres=@genres,rating=@rating,minutes=@minutes,language=@language,release_date=@release,
                trailer=@trailer,poster=@poster WHERE id=@id;
            IF @@ROWCOUNT=0 THROW 50012,N'Phim không còn trong danh sách.',1;
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Xóa phim và các suất của phim trong giao dịch, sau khi kiểm tra lịch sử hóa đơn.
CREATE OR ALTER PROCEDURE dbo.cd_api_DeleteMovie
    @actor int, @id int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF EXISTS (SELECT 1 FROM dbo.cd_order o JOIN dbo.cd_show s ON s.id=o.show_id WHERE s.movie_id=@id)
            THROW 50012,N'Phim đã có giao dịch bán vé nên không thể xóa.',1;
        DELETE dbo.cd_show WHERE movie_id=@id;
        DELETE dbo.cd_movie WHERE id=@id;
        IF @@ROWCOUNT=0 THROW 50012,N'Phim không còn trong danh sách.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Cập nhật trạng thái phim. Phim cần có ít nhất một suất để chuyển sang đang chiếu hoặc đặt trước.
CREATE OR ALTER PROCEDURE dbo.cd_api_SetMovieStatus
    @actor int, @id int, @status varchar(10)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF @status IN ('NOW','PRESALE') AND NOT EXISTS (SELECT 1 FROM dbo.cd_show WHERE movie_id=@id)
            THROW 50012,N'Bạn cần cài lịch chiếu cho phim trước khi đổi sang trạng thái này.',1;
        UPDATE dbo.cd_movie SET status=@status WHERE id=@id;
        IF @@ROWCOUNT=0 THROW 50012,N'Phim không còn trong danh sách.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Hàm dùng chung cho mở bán và tính tiền ghế.
-- ===== Quy tắc khóa suất và tính giá vé =====
-- Xác định suất bị khóa thủ công hay tự khóa từ phút thứ 10. Cờ mở lại chỉ bỏ qua khóa tự động.
CREATE OR ALTER FUNCTION dbo.cd_api_BookingLocked(@starts datetime2(0), @locked bit, @override bit, @now datetime2(3))
RETURNS bit
AS
BEGIN
    RETURN CASE WHEN @locked=1 OR (@override=0 AND @now>=DATEADD(minute,10,@starts)) THEN 1 ELSE 0 END;
END;
GO

-- Tra giá theo loại ghế. Cộng 5.000 đồng vào giá ghế thứ Bảy và Chủ nhật.
CREATE OR ALTER FUNCTION dbo.cd_api_SeatPrice(@kind varchar(8), @day date)
RETURNS int
AS
BEGIN
    RETURN CASE @kind WHEN 'PAIR' THEN 150000 WHEN 'VIP' THEN 80000 ELSE 70000 END
        + CASE WHEN ((DATEDIFF(day,CONVERT(date,'19000101',112),@day)%7+7)%7) IN (5,6) THEN 5000 ELSE 0 END;
END;
GO

-- ===== Lập lịch và danh sách suất chiếu =====
-- Đọc lịch của phim kèm giờ tự khóa và số ghế đã bán để hiển thị trong phần quản lý lịch.
CREATE OR ALTER PROCEDURE dbo.cd_api_Slots
    @movie int
AS
BEGIN
    SET NOCOUNT ON;
    SELECT s.*, DATEADD(minute,10,s.starts_at) AS booking_cutoff,
           (SELECT COUNT(*) FROM dbo.cd_ticket t WHERE t.show_id=s.id) AS sold
    FROM dbo.cd_show s WHERE s.movie_id=@movie ORDER BY starts_at,room_id;
END;
GO

-- Trả về các suất để chọn vé, số ghế còn trống, trạng thái và khả năng mở bán theo giờ SQL Server.
-- Ghế đã bán và còn trống theo suất. Quy tắc khóa bán được áp dụng trong thủ tục chọn suất.
CREATE OR ALTER VIEW dbo.vw_GheTrongTheoSuat
AS
    SELECT s.id,s.movie_id,m.title,m.status AS movie_status,s.room_id,s.starts_at,s.ends_at,
           s.locked,s.booking_override,capacity.total_seats,sold.sold_seats,
           capacity.total_seats-sold.sold_seats AS free_seats
    FROM dbo.cd_show s JOIN dbo.cd_movie m ON m.id=s.movie_id
    CROSS APPLY (SELECT COUNT(*) AS total_seats FROM dbo.cd_seat) capacity
    CROSS APPLY (SELECT COUNT(*) AS sold_seats FROM dbo.cd_ticket t WHERE t.show_id=s.id) sold;
GO

CREATE OR ALTER PROCEDURE dbo.cd_api_BookingShows
    @movie int, @now datetime2(3) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET @now=COALESCE(@now,SYSDATETIME());
    SELECT s.id,s.room_id,s.starts_at,CONVERT(date,s.starts_at) AS show_day,s.free_seats,
        CAST(CASE WHEN s.sold_seats>0 THEN 1 ELSE 0 END AS bit) AS has_sales,
        CAST(CASE WHEN status.code='OPEN' THEN 1 ELSE 0 END AS bit) AS can_book,
        CAST(CASE WHEN status.code IN ('LOCKED','AUTO_LOCKED') THEN 1 ELSE 0 END AS bit) AS is_locked,
        status.code AS booking_status
    FROM dbo.vw_GheTrongTheoSuat s
    CROSS APPLY (VALUES(CASE
        WHEN s.locked=1 THEN 'LOCKED'
        WHEN dbo.cd_api_BookingLocked(s.starts_at,s.locked,s.booking_override,@now)=1 THEN 'AUTO_LOCKED'
        WHEN s.movie_status='UPCOMING' THEN 'UNAVAILABLE'
        WHEN s.free_seats<=0 THEN 'SOLD_OUT'
        ELSE 'OPEN' END)) status(code)
    WHERE s.movie_id=@movie AND (s.starts_at>=CONVERT(date,@now) OR s.ends_at>@now)
    ORDER BY s.starts_at,s.room_id;
END;
GO

-- Kiểm tra suất đã bị thay đổi, đã bắt đầu hoặc có hóa đơn trước khi cho phép sửa hay bỏ suất.
CREATE OR ALTER PROCEDURE dbo.cd_api_CheckEditableSlot
    @actor int, @movie int, @id int, @room int, @starts datetime2(0), @locked bit, @override bit, @now datetime2(3) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET @now=COALESCE(@now,SYSDATETIME());
    EXEC dbo.cd_api_RequireAdmin @actor;
    IF NOT EXISTS (
        SELECT 1 FROM dbo.cd_show WHERE id=@id AND movie_id=@movie AND room_id=@room
            AND starts_at=@starts AND locked=@locked AND booking_override=@override
    ) THROW 50012,N'Lịch đã thay đổi. Hãy mở lại màn hình lập lịch.',1;
    IF @starts<=@now OR EXISTS (SELECT 1 FROM dbo.cd_order WHERE show_id=@id)
        THROW 50012,N'Suất đã bắt đầu hoặc đã có hóa đơn, không thể sửa hay bỏ suất.',1;
END;
GO

-- So sánh lịch gốc với lịch đang sửa, kiểm tra ngày còn thiếu suất và lưu thay đổi trong một giao dịch.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveSchedule
    @actor int, @movie int, @duration int, @original nvarchar(max), @draft nvarchar(max),
    @selectedDays nvarchar(max), @now datetime2(3) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET @now=COALESCE(@now,SYSDATETIME());
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF NOT EXISTS (SELECT 1 FROM dbo.cd_movie WHERE id=@movie AND minutes=@duration)
            THROW 50012,N'Thông tin phim đã thay đổi. Hãy mở lại cửa sổ lập lịch.',1;

        -- OPENJSON chuyển bản gốc và bản chỉnh sửa thành các bảng để đối chiếu.
        DECLARE @before table (id int PRIMARY KEY,room_id int NOT NULL,starts_at datetime2(0) NOT NULL,
            locked bit NOT NULL,booking_override bit NOT NULL);
        INSERT @before SELECT id,room_id,starts_at,locked,booking_override FROM OPENJSON(@original)
        WITH(id int,room_id int,starts_at datetime2(0),locked bit,booking_override bit);

        DECLARE @after table (line int IDENTITY PRIMARY KEY,id int NOT NULL,room_id int NOT NULL,
            starts_at datetime2(0) NOT NULL,locked bit NOT NULL);
        INSERT @after SELECT id,room_id,starts_at,locked FROM OPENJSON(@draft)
        WITH(id int,room_id int,starts_at datetime2(0),locked bit);

        IF NOT EXISTS (SELECT 1 FROM @before) AND NOT EXISTS (SELECT 1 FROM @after)
            THROW 50012,N'Thêm ít nhất một suất chiếu.',1;
        -- Tìm các ngày đã chọn mà bản chỉnh sửa chưa có suất nào.
        DECLARE @missing nvarchar(2000);
        SELECT @missing=STRING_AGG(CONVERT(nvarchar(max),CONVERT(char(10),d.chosen,103)),N', ')
            WITHIN GROUP (ORDER BY d.chosen)
        FROM OPENJSON(@selectedDays) WITH(chosen date '$') d
        WHERE NOT EXISTS (SELECT 1 FROM @after a WHERE CONVERT(date,a.starts_at)=d.chosen);
        IF @missing IS NOT NULL
        BEGIN
            SET @missing=CONCAT(N'Mỗi ngày đã chọn cần ít nhất một suất chiếu. Chưa có suất vào ngày ',@missing,N'.');
            THROW 50012,@missing,1;
        END;

        -- Tìm các suất bị bỏ hoặc đổi giờ/phòng. Đối chiếu bản gốc trước khi sửa dữ liệu.
        DECLARE @removed table(id int PRIMARY KEY);
        INSERT @removed SELECT b.id FROM @before b WHERE NOT EXISTS (
            SELECT 1 FROM @after a WHERE a.id=b.id AND a.room_id=b.room_id AND a.starts_at=b.starts_at);
        IF EXISTS (
            SELECT 1 FROM @removed r JOIN @before b ON b.id=r.id
            LEFT JOIN dbo.cd_show s ON s.id=b.id AND s.movie_id=@movie
                AND s.room_id=b.room_id AND s.starts_at=b.starts_at
                AND s.locked=b.locked AND s.booking_override=b.booking_override
            WHERE s.id IS NULL
        ) THROW 50012,N'Lịch đã thay đổi. Hãy mở lại màn hình lập lịch.',1;
        IF EXISTS (
            SELECT 1 FROM @removed r JOIN dbo.cd_show s ON s.id=r.id
            WHERE s.starts_at<=@now OR EXISTS (SELECT 1 FROM dbo.cd_order o WHERE o.show_id=s.id)
        ) THROW 50012,N'Suất đã bắt đầu hoặc đã có hóa đơn, không thể sửa hay bỏ suất.',1;

        -- Tính giờ chiếm phòng đến hết thời lượng phim và 15 phút dọn phòng.
        DECLARE @added table(line int PRIMARY KEY,room_id int NOT NULL,starts_at datetime2(0) NOT NULL,
            ends_at datetime2(0) NOT NULL,locked bit NOT NULL);
        INSERT @added
        SELECT a.line,a.room_id,a.starts_at,DATEADD(minute,@duration+15,a.starts_at),a.locked
        FROM @after a WHERE NOT EXISTS (
            SELECT 1 FROM @before b WHERE b.id=a.id AND b.starts_at=a.starts_at AND b.room_id=a.room_id);
        IF EXISTS (SELECT 1 FROM @added a WHERE a.starts_at<=@now OR DATEPART(hour,a.starts_at)<7)
            THROW 50012,N'Chỉ được thêm lịch tương lai từ 07:00 đến trước 24:00.',1;
        IF EXISTS (
            -- Kiểm tra giao nhau trong bản sửa và với lịch đã lưu. Cùng phim hoặc cùng phòng thì không được chồng giờ.
            SELECT 1 FROM @added a JOIN @added b ON a.line<b.line AND a.starts_at<b.ends_at AND b.starts_at<a.ends_at
        ) OR EXISTS (
            SELECT 1 FROM @added a JOIN dbo.cd_show s ON (s.movie_id=@movie OR s.room_id=a.room_id)
                AND a.starts_at<s.ends_at AND s.starts_at<a.ends_at
            WHERE NOT EXISTS (SELECT 1 FROM @removed r WHERE r.id=s.id)
        ) THROW 50012,N'Giờ này trùng với suất của phim hoặc suất đã có trong phòng.',1;
        DELETE s FROM dbo.cd_show s JOIN @removed r ON r.id=s.id;
        INSERT dbo.cd_show(movie_id,room_id,starts_at,ends_at,locked)
        SELECT @movie,room_id,starts_at,ends_at,locked FROM @added;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Tìm các khoảng giờ có thể bắt đầu suất cho từng ngày và phòng, có tính các suất trong bản sửa.
CREATE OR ALTER PROCEDURE dbo.cd_api_Availability
    @movie int, @duration int, @first date, @last date, @original nvarchar(max),
    @draft nvarchar(max), @now datetime2(3) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET @now=COALESCE(@now,SYSDATETIME());
    IF DATEDIFF(day,@first,@last) NOT BETWEEN 0 AND 31
        THROW 50012,N'Khoảng ngày kiểm tra lịch không hợp lệ.',1;
    -- Kết hợp lịch đã lưu với lịch trong bản sửa để lập danh sách khoảng thời gian bận.
    CREATE TABLE #busy(movie_id int,room_id int,starts_at datetime2(0),ends_at datetime2(0));
    INSERT #busy
    SELECT movie_id,room_id,starts_at,ends_at FROM dbo.cd_show s
    WHERE s.starts_at<DATEADD(day,2,CONVERT(datetime2,@last)) AND s.ends_at>@first
        AND NOT (s.movie_id=@movie AND EXISTS (SELECT 1 FROM OPENJSON(@original) j WHERE TRY_CONVERT(int,j.value)=s.id));
    INSERT #busy
    SELECT @movie,room_id,starts_at,ends_at FROM OPENJSON(@draft)
    WITH(room_id int,starts_at datetime2(0),ends_at datetime2(0));
    -- Thử từng phút từ 07:00 đến 23:59, rồi nhóm các phút còn trống liên tiếp thành khoảng.
    ;WITH digits(n) AS (SELECT n FROM (VALUES (0),(1),(2),(3),(4),(5),(6),(7),(8),(9)) v(n)),
    minutes(n) AS (
        SELECT a.n+10*b.n+100*c.n+1000*d.n FROM digits a CROSS JOIN digits b CROSS JOIN digits c CROSS JOIN digits d
        WHERE a.n+10*b.n+100*c.n+1000*d.n BETWEEN 420 AND 1439
    ),
    days(day) AS (
        SELECT @first UNION ALL SELECT DATEADD(day,1,day) FROM days WHERE day<@last
    ),
    free AS (
        SELECT day,r.id room_id,n,n-ROW_NUMBER() OVER(PARTITION BY day,r.id ORDER BY n) AS span
        FROM days CROSS JOIN minutes CROSS JOIN dbo.cd_room r
        CROSS APPLY (VALUES(DATEADD(minute,n,CONVERT(datetime2,day)))) t(starts_at)
        WHERE t.starts_at>@now AND NOT EXISTS (
            SELECT 1 FROM #busy b WHERE (b.movie_id=@movie OR b.room_id=r.id)
                AND b.starts_at<DATEADD(minute,@duration+15,t.starts_at) AND b.ends_at>t.starts_at)
    )
    SELECT day,room_id,MIN(n) AS first_minute,MAX(n) AS last_minute
    FROM free GROUP BY day,room_id,span ORDER BY day,room_id,first_minute OPTION(MAXRECURSION 32);
END;
GO

-- Chuyển trạng thái khóa hoặc mở. Nếu đã qua mốc tự khóa, lệnh mở bật cờ cho phép mở bán lại.
CREATE OR ALTER PROCEDURE dbo.cd_api_ToggleShowLock
    @actor int, @show int, @now datetime2(3) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET @now=COALESCE(@now,SYSDATETIME());
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        DECLARE @starts datetime2(0),@locked bit,@override bit;
        SELECT @starts=starts_at,@locked=locked,@override=booking_override FROM dbo.cd_show WHERE id=@show;
        IF @starts IS NULL THROW 50012,N'Suất chiếu không còn tồn tại.',1;
        DECLARE @automatic bit=CASE WHEN @now>=DATEADD(minute,10,@starts) THEN 1 ELSE 0 END;
        DECLARE @reopen bit=dbo.cd_api_BookingLocked(@starts,@locked,@override,@now);
        UPDATE dbo.cd_show SET locked=1-@reopen,
            booking_override=CASE WHEN @reopen=1 AND @automatic=1 THEN 1 ELSE 0 END WHERE id=@show;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- ===== Sơ đồ ghế, đặt vé và hủy hóa đơn =====
-- Đọc mã ghế đã bán của một suất cùng mã hóa đơn để hiển thị sơ đồ ghế.
CREATE OR ALTER PROCEDURE dbo.cd_api_SoldSeats
    @show int
AS
BEGIN
    SET NOCOUNT ON;
    SELECT seat_code,order_id FROM dbo.cd_ticket WHERE show_id=@show ORDER BY seat_code;
END;
GO

-- Đọc sơ đồ từ danh mục ghế và trả loại ghế, giá ghế theo ngày của suất.
CREATE OR ALTER PROCEDURE dbo.cd_api_SeatPrices
    @show int
AS
BEGIN
    SET NOCOUNT ON;
    SELECT a.code,a.kind,dbo.cd_api_SeatPrice(a.kind,CAST(s.starts_at AS date)) AS price
    FROM dbo.cd_show s CROSS JOIN dbo.cd_seat a WHERE s.id=@show ORDER BY a.code;
END;
GO

-- Đếm ghế thường, VIP, đôi và tính tạm tổng tiền vé theo các ghế đang chọn.
CREATE OR ALTER PROCEDURE dbo.cd_api_SeatPreview
    @show int, @seats nvarchar(max)
AS
BEGIN
    SET NOCOUNT ON;
    SELECT COUNT(CASE WHEN a.kind='STANDARD' THEN 1 END) AS standard_count,
           COUNT(CASE WHEN a.kind='VIP' THEN 1 END) AS vip_count,
           COUNT(CASE WHEN a.kind='PAIR' THEN 1 END) AS pair_count,
           COALESCE(SUM(CONVERT(bigint,dbo.cd_api_SeatPrice(a.kind,CONVERT(date,s.starts_at)))),0) AS total
    FROM dbo.cd_show s CROSS JOIN dbo.cd_seat a
    WHERE s.id=@show AND EXISTS (SELECT 1 FROM OPENJSON(@seats) j WHERE j.value=a.code);
END;
GO

-- Xem trước các hóa đơn bị ảnh hưởng và tất cả ghế sẽ được giải phóng khi xác nhận hủy.
CREATE OR ALTER PROCEDURE dbo.cd_api_CancelSelection
    @actor int, @show int, @seats nvarchar(max)
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    DECLARE @picked table(code varchar(3) PRIMARY KEY, invoice int NOT NULL);
    INSERT @picked
    SELECT t.seat_code,t.order_id
    FROM dbo.cd_ticket t JOIN dbo.cd_order o ON o.id=t.order_id
    WHERE t.show_id=@show AND o.cancelled_at IS NULL
        AND EXISTS (SELECT 1 FROM OPENJSON(@seats) j WHERE j.value=t.seat_code);
    SELECT COUNT(*) AS selected_seats,COUNT(DISTINCT invoice) AS selected_invoices,
        (SELECT STRING_AGG(CONCAT('#',invoice),', ') WITHIN GROUP (ORDER BY invoice)
            FROM (SELECT DISTINCT invoice FROM @picked) orders) AS invoices,
        (SELECT STRING_AGG(t.seat_code,', ') WITHIN GROUP (ORDER BY t.seat_code)
            FROM dbo.cd_ticket t WHERE t.show_id=@show
                AND EXISTS (SELECT 1 FROM @picked p WHERE p.invoice=t.order_id)) AS released_seats
    FROM @picked;
END;
GO

-- Hủy theo mã hóa đơn hoặc từ ghế đã bán. Hoàn lại tồn kho và giải phóng toàn bộ ghế trong hóa đơn.
CREATE OR ALTER PROCEDURE dbo.cd_api_CancelOrders
    @actor int, @order int = NULL, @show int = NULL, @seats nvarchar(max) = N'[]'
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        -- Xác định hóa đơn cần hủy từ mã hóa đơn trực tiếp hoặc từ các ghế đã chọn.
        DECLARE @affected table(id int PRIMARY KEY);
        IF @order IS NOT NULL
            INSERT @affected VALUES(@order);
        ELSE
        BEGIN
            DECLARE @chosen table(seat varchar(3),invoice int);
            INSERT @chosen SELECT seat,invoice FROM OPENJSON(@seats) WITH(seat varchar(3),invoice int);
            IF NOT EXISTS (SELECT 1 FROM @chosen) THROW 50012,N'Chọn ít nhất một ghế đã đặt.',1;
            IF EXISTS (
                SELECT 1 FROM @chosen c WHERE NOT EXISTS (
                    SELECT 1 FROM dbo.cd_ticket t JOIN dbo.cd_order o ON o.id=t.order_id
                    WHERE t.show_id=@show AND t.seat_code=c.seat AND t.order_id=c.invoice AND o.cancelled_at IS NULL
                )
            ) THROW 50012,N'Ghế đã thay đổi. Hãy mở lại sơ đồ ghế.',1;
            INSERT @affected SELECT DISTINCT invoice FROM @chosen;
        END;
        -- Đánh dấu hủy, hoàn tồn kho và xóa lượt giữ ghế trong cùng giao dịch.
        DECLARE @count int=(SELECT COUNT(*) FROM @affected);
        UPDATE o SET cancelled_at=SYSDATETIME() FROM dbo.cd_order o JOIN @affected a ON a.id=o.id
        WHERE o.cancelled_at IS NULL;
        IF @@ROWCOUNT<>@count THROW 50012,N'Hóa đơn đã hủy hoặc không còn tồn tại.',1;
        UPDATE p SET stock=p.stock+items.quantity
        FROM dbo.cd_product p JOIN (
            SELECT i.product_id,SUM(CONVERT(bigint,i.quantity)) AS quantity
            FROM dbo.cd_order_product i JOIN @affected a ON a.id=i.order_id GROUP BY i.product_id
        ) items ON items.product_id=p.id;
        DELETE t FROM dbo.cd_ticket t JOIN @affected a ON a.id=t.order_id;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- ===== Khách hàng thân thiết =====
-- Danh bạ khách hàng tách khỏi tài khoản đăng nhập. Mỗi số điện thoại đã chuẩn hóa chỉ có một hồ sơ đang hoạt động.
IF OBJECT_ID(N'dbo.cd_loyalty_customer',N'U') IS NULL
BEGIN
    CREATE TABLE dbo.cd_loyalty_customer (
        id int IDENTITY PRIMARY KEY,
        name nvarchar(120) NOT NULL,
        phone varchar(15) COLLATE Latin1_General_100_BIN2 NOT NULL,
        email nvarchar(254) NULL
    );
END;
GO

-- Điểm ban đầu mặc định là 0. Chỉ quản lý được nhập điểm lúc đăng ký khách.
IF COL_LENGTH(N'dbo.cd_loyalty_customer',N'initial_points') IS NULL
    ALTER TABLE dbo.cd_loyalty_customer ADD initial_points int NOT NULL
        CONSTRAINT cd_loyalty_initial_points_default DEFAULT (0) WITH VALUES,
        CONSTRAINT cd_loyalty_initial_points_valid CHECK (initial_points>=0);
GO

-- Đánh dấu xóa để ẩn khách hàng khỏi danh bạ và thanh toán, đồng thời giữ liên kết hóa đơn.
IF COL_LENGTH(N'dbo.cd_loyalty_customer',N'deleted_at') IS NULL
    ALTER TABLE dbo.cd_loyalty_customer ADD deleted_at datetime2(0) NULL;
GO

-- Giữ số điện thoại trên hồ sơ đã xóa để tra lịch sử. Chỉ khóa trùng trên hồ sơ đang hoạt động.
IF NOT EXISTS (SELECT 1 FROM sys.indexes
               WHERE object_id=OBJECT_ID(N'dbo.cd_loyalty_customer') AND name=N'cd_loyalty_active_phone')
    CREATE UNIQUE INDEX cd_loyalty_active_phone ON dbo.cd_loyalty_customer(phone)
        WHERE deleted_at IS NULL;

-- Gỡ ràng buộc UNIQUE cũ trên số điện thoại, kể cả khi SQL Server tự đặt tên.
DECLARE @legacyPhoneConstraint sysname;
SELECT @legacyPhoneConstraint=k.name
FROM sys.key_constraints k
JOIN sys.index_columns ic ON ic.object_id=k.parent_object_id AND ic.index_id=k.unique_index_id
JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
WHERE k.parent_object_id=OBJECT_ID(N'dbo.cd_loyalty_customer') AND k.type='UQ'
    AND ic.key_ordinal=1 AND c.name=N'phone'
    AND NOT EXISTS (SELECT 1 FROM sys.index_columns other
                    WHERE other.object_id=ic.object_id AND other.index_id=ic.index_id AND other.key_ordinal>1);
IF @legacyPhoneConstraint IS NOT NULL
BEGIN
    DECLARE @dropPhoneConstraint nvarchar(300)=
        N'ALTER TABLE dbo.cd_loyalty_customer DROP CONSTRAINT '+QUOTENAME(@legacyPhoneConstraint);
    EXEC sys.sp_executesql @dropPhoneConstraint;
END;
GO

-- Mỗi hóa đơn có tối đa một giao dịch tích hoặc dùng điểm. Hóa đơn cũ không cần tạo bản ghi.
IF OBJECT_ID(N'dbo.cd_loyalty_order',N'U') IS NULL
BEGIN
    CREATE TABLE dbo.cd_loyalty_order (
        order_id int PRIMARY KEY REFERENCES dbo.cd_order(id),
        customer_id int NOT NULL REFERENCES dbo.cd_loyalty_customer(id),
        earned bigint NOT NULL,
        spent bigint NOT NULL,
        CONSTRAINT cd_loyalty_amounts CHECK (earned>=0 AND spent>=0 AND (earned=0 OR spent=0))
    );
    CREATE INDEX cd_loyalty_order_customer ON dbo.cd_loyalty_order(customer_id) INCLUDE (earned,spent);
END;
GO

-- Số dư gồm điểm ban đầu và thay đổi điểm của hóa đơn còn hiệu lực. Điểm khả dụng tối thiểu là 0.
CREATE OR ALTER VIEW dbo.cd_loyalty_balance
AS
    SELECT c.id,c.name,c.phone,c.email,
           CASE WHEN totals.points>0 THEN totals.points ELSE CONVERT(bigint,0) END AS points
    FROM dbo.cd_loyalty_customer c
    OUTER APPLY (
        SELECT SUM(l.earned-l.spent) AS net
        FROM dbo.cd_loyalty_order l JOIN dbo.cd_order o ON o.id=l.order_id
        WHERE l.customer_id=c.id AND o.cancelled_at IS NULL
    ) balance
    CROSS APPLY (VALUES(CONVERT(bigint,c.initial_points)+COALESCE(balance.net,0))) totals(points)
    WHERE c.deleted_at IS NULL;
GO

-- Bỏ dấu phân cách thông dụng và đổi đầu +84 thành 0 trước khi so sánh số điện thoại.
CREATE OR ALTER FUNCTION dbo.cd_api_NormalizePhone(@raw nvarchar(80))
RETURNS varchar(15)
AS
BEGIN
    DECLARE @phone nvarchar(80)=TRIM(@raw);
    SET @phone=REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(@phone,N' ',N''),N'.',N''),N'-',N''),N'(',N''),N')',N'');
    IF LEFT(@phone,3)=N'+84' SET @phone=N'0'+SUBSTRING(@phone,4,80);
    ELSE IF LEFT(@phone,1)=N'+' SET @phone=SUBSTRING(@phone,2,80);
    IF @phone IS NULL OR LEN(@phone) NOT BETWEEN 9 AND 15
        OR @phone COLLATE Latin1_General_100_BIN2 LIKE N'%[^0-9]%' RETURN NULL;
    RETURN CONVERT(varchar(15),@phone);
END;
GO

-- Chỉ quản lý hoặc thu ngân đang hoạt động được thao tác với danh bạ và điểm.
CREATE OR ALTER PROCEDURE dbo.cd_api_RequireLoyaltyAccess @actor int
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT EXISTS (SELECT 1 FROM dbo.cd_account
        WHERE id=@actor AND deleted_at IS NULL AND (admin=1 OR staff=1))
        THROW 50011,N'Chỉ quản lý và thu ngân được sử dụng tính năng khách hàng thân thiết.',1;
END;
GO

-- Liệt kê toàn bộ khách hàng và điểm khả dụng.
CREATE OR ALTER PROCEDURE dbo.cd_api_LoyaltyCustomers @actor int
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireLoyaltyAccess @actor;
    SELECT id,name,phone,email,points FROM dbo.cd_loyalty_balance ORDER BY name,phone;
END;
GO

-- Tra cứu khách hàng và điểm theo số điện thoại.
CREATE OR ALTER PROCEDURE dbo.cd_api_LoyaltyCustomer @actor int, @rawPhone nvarchar(80)
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireLoyaltyAccess @actor;
    DECLARE @phone varchar(15)=dbo.cd_api_NormalizePhone(@rawPhone);
    IF @phone IS NULL THROW 50012,N'Số điện thoại không hợp lệ.',1;
    SELECT id,name,phone,email,points FROM dbo.cd_loyalty_balance WHERE phone=@phone;
END;
GO

-- Chuẩn hóa và kiểm tra dữ liệu dùng chung cho cả đăng ký và chỉnh sửa.
CREATE OR ALTER PROCEDURE dbo.cd_api_ValidateLoyaltyProfile
    @name nvarchar(max) OUTPUT, @rawPhone nvarchar(80), @email nvarchar(max) OUTPUT,
    @phone varchar(15) OUTPUT
AS
BEGIN
    SET NOCOUNT ON;
    SET @name=NULLIF(TRIM(@name),N'');
    SET @email=NULLIF(TRIM(@email),N'');
    SET @phone=dbo.cd_api_NormalizePhone(@rawPhone);
    IF @name IS NULL OR DATALENGTH(@name)>240 THROW 50012,N'Nhập tên khách hàng từ 1 đến 120 ký tự.',1;
    IF @phone IS NULL THROW 50012,N'Số điện thoại không hợp lệ.',1;
    IF @email IS NOT NULL AND (DATALENGTH(@email)>508 OR @email NOT LIKE N'%_@_%._%'
        OR @email LIKE N'% %' OR LEN(@email)-LEN(REPLACE(@email,N'@',N''))<>1)
        THROW 50012,N'Email không hợp lệ.',1;
END;
GO

-- Đăng ký tài khoản khách công khai. Quyền luôn được đặt bằng SQL, không nhận chức vụ từ form.
CREATE OR ALTER PROCEDURE dbo.cd_api_RegisterCustomerAccount
    @name nvarchar(max), @username nvarchar(max), @rawPhone nvarchar(80), @email nvarchar(max), @hash varchar(200)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        DECLARE @phone varchar(15);
        EXEC dbo.cd_api_ValidateLoyaltyProfile @name OUTPUT,@rawPhone,@email OUTPUT,@phone OUTPUT;
        SET @username=NULLIF(TRIM(@username),N'');
        IF @username IS NULL OR DATALENGTH(@username)>120 OR @hash IS NULL OR @hash=''
            THROW 50012,N'Nhập tên đăng nhập và mật khẩu hợp lệ.',1;
        IF @email IS NULL THROW 50012,N'Nhập email tài khoản.',1;
        IF EXISTS (SELECT 1 FROM dbo.cd_account WHERE username=@username)
            THROW 50012,N'Tên đăng nhập đã được sử dụng.',1;
        IF EXISTS (SELECT 1 FROM dbo.cd_account WHERE admin=0 AND staff=0 AND deleted_at IS NULL
            AND dbo.cd_api_NormalizePhone(phone)=@phone)
            THROW 50012,N'Số điện thoại này đã được dùng cho một tài khoản khách.',1;
        INSERT dbo.cd_account(name,username,password_hash,email,phone,admin,staff)
        VALUES(@name,@username,@hash,@email,@phone,0,0);
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Chỉ trả hồ sơ và điểm gắn với số điện thoại của tài khoản khách đang hoạt động.
CREATE OR ALTER PROCEDURE dbo.cd_api_CustomerAccount @actor int
AS
BEGIN
    SET NOCOUNT ON;
    SELECT a.name,a.username,a.phone,a.email,l.id AS loyalty_id,l.points
    FROM dbo.cd_account a LEFT JOIN dbo.cd_loyalty_balance l ON l.phone=dbo.cd_api_NormalizePhone(a.phone)
    WHERE a.id=@actor AND a.deleted_at IS NULL AND a.admin=0 AND a.staff=0;
    IF @@ROWCOUNT<>1 THROW 50012,N'Tài khoản khách không còn hoạt động.',1;
END;
GO

-- Đăng ký khách với số điện thoại duy nhất. Email và điểm ban đầu có thể để trống.
CREATE OR ALTER PROCEDURE dbo.cd_api_AddLoyaltyCustomer
    @actor int, @name nvarchar(max), @rawPhone nvarchar(80), @email nvarchar(max),
    @initialPoints nvarchar(max)=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        DECLARE @phone varchar(15);
        EXEC dbo.cd_api_ValidateLoyaltyProfile @name OUTPUT,@rawPhone,@email OUTPUT,@phone OUTPUT;
        IF NOT EXISTS (SELECT 1 FROM dbo.cd_account WHERE id=@actor AND deleted_at IS NULL
            AND (admin=1 OR staff=1 OR dbo.cd_api_NormalizePhone(phone)=@phone))
            THROW 50011,N'Khách chỉ được đăng ký thân thiết bằng số điện thoại của tài khoản.',1;
        IF EXISTS (SELECT 1 FROM dbo.cd_loyalty_customer WHERE phone=@phone AND deleted_at IS NULL)
            THROW 50012,N'Số điện thoại này đã được đăng ký.',1;
        SET @initialPoints=NULLIF(TRIM(@initialPoints),N'');
        DECLARE @points int=0;
        IF @initialPoints IS NOT NULL
        BEGIN
            EXEC dbo.cd_api_RequireAdmin @actor;
            SET @points=TRY_CONVERT(int,@initialPoints);
            IF @points IS NULL OR @initialPoints COLLATE Latin1_General_100_BIN2 LIKE N'%[^0-9]%'
                THROW 50012,N'Điểm ban đầu phải là số nguyên từ 0 đến 2.147.483.647.',1;
        END;
        INSERT dbo.cd_loyalty_customer(name,phone,email,initial_points)
        VALUES(@name,@phone,@email,@points);
        DECLARE @id int=CONVERT(int,SCOPE_IDENTITY());
        COMMIT TRANSACTION;
        SELECT id,name,phone,email,points FROM dbo.cd_loyalty_balance WHERE id=@id;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Sửa tên, điện thoại, email của khách còn hoạt động. Giữ nguyên điểm và kiểm tra dữ liệu đã đọc.
CREATE OR ALTER PROCEDURE dbo.cd_api_UpdateLoyaltyCustomer
    @actor int, @customer int, @oldName nvarchar(120), @oldPhone varchar(15), @oldEmail nvarchar(254),
    @name nvarchar(max), @rawPhone nvarchar(80), @email nvarchar(max)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireLoyaltyAccess @actor;
        DECLARE @phone varchar(15);
        EXEC dbo.cd_api_ValidateLoyaltyProfile @name OUTPUT,@rawPhone,@email OUTPUT,@phone OUTPUT;
        IF EXISTS (SELECT 1 FROM dbo.cd_loyalty_customer WHERE phone=@phone AND deleted_at IS NULL AND id<>@customer)
            THROW 50012,N'Số điện thoại này đã được đăng ký.',1;
        UPDATE dbo.cd_loyalty_customer SET name=@name,phone=@phone,email=@email
        WHERE id=@customer AND deleted_at IS NULL AND phone=@oldPhone
            AND name COLLATE Latin1_General_100_BIN2=@oldName
            AND COALESCE(email,N'') COLLATE Latin1_General_100_BIN2=@oldEmail;
        IF @@ROWCOUNT<>1 THROW 50012,N'Hồ sơ đã thay đổi hoặc đã bị xóa. Hãy tải lại danh sách.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Ẩn hồ sơ khỏi danh sách và tra cứu. Giữ giao dịch điểm và số điện thoại theo hồ sơ cũ.
CREATE OR ALTER PROCEDURE dbo.cd_api_DeleteLoyaltyCustomer
    @actor int, @customer int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireLoyaltyAccess @actor;
        UPDATE dbo.cd_loyalty_customer SET deleted_at=SYSDATETIME()
        WHERE id=@customer AND deleted_at IS NULL;
        IF @@ROWCOUNT<>1 THROW 50012,N'Khách hàng không còn trong danh sách.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Mã đã có được giữ trong phạm vi nhân viên. Quản lý có thể mở cho toàn bộ khách hàng.
IF COL_LENGTH(N'dbo.cd_discount',N'public_for_customers') IS NULL
    ALTER TABLE dbo.cd_discount ADD public_for_customers bit NOT NULL
        CONSTRAINT cd_discount_public_default DEFAULT (0) WITH VALUES;
GO

-- Báo giá khi chưa truyền tài khoản thanh toán. Khi xác nhận, kiểm tra lại giá rồi lưu hóa đơn, vé và tồn kho.
CREATE OR ALTER PROCEDURE dbo.cd_api_Booking
    @show int, @seats nvarchar(max), @food nvarchar(max), @code varchar(40),
    @now datetime2(3) = NULL, @account int = NULL, @signature varchar(64) = NULL,
    @customer int = NULL, @loyalty varchar(5) = NULL, @loyaltyActor int = NULL,
    @pointsRequested nvarchar(max) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        SET @now=COALESCE(@now,SYSDATETIME());
        DECLARE @start datetime2(0), @locked bit, @override bit, @status varchar(10);
        SELECT @start=s.starts_at,@locked=s.locked,@override=s.booking_override,@status=m.status
        FROM dbo.cd_show s JOIN dbo.cd_movie m ON m.id=s.movie_id WHERE s.id=@show;
        IF @start IS NULL THROW 50012,N'Suất chiếu đã thay đổi.',1;
        IF dbo.cd_api_BookingLocked(@start,@locked,@override,@now)=1 OR @status='UPCOMING'
            THROW 50012,N'Suất chiếu đã khóa hoặc chưa mở bán.',1;
        DECLARE @actor int=COALESCE(@account,@loyaltyActor);
        DECLARE @employee bit=NULL,@phone varchar(15);
        IF @actor IS NOT NULL
        BEGIN
            SELECT @employee=CASE WHEN admin=1 OR staff=1 THEN 1 ELSE 0 END,
                   @phone=dbo.cd_api_NormalizePhone(phone)
            FROM dbo.cd_account WHERE id=@actor AND deleted_at IS NULL;
            IF @employee IS NULL THROW 50012,N'Tài khoản không còn hoạt động.',1;
        END;
        IF @employee=0
        BEGIN
            IF @customer IS NOT NULL THROW 50011,N'Khách chỉ được dùng điểm của tài khoản mình.',1;
            SELECT @customer=id FROM dbo.cd_loyalty_balance WHERE phone=@phone;
            IF @customer IS NOT NULL SET @loyalty=COALESCE(@loyalty,'EARN');
        END;

        -- Kiểm tra mã ghế và đối chiếu ghế đã bán trước khi tính giá.
        DECLARE @seatInput table(code nvarchar(40) NOT NULL);
        INSERT @seatInput SELECT value FROM OPENJSON(@seats);
        IF NOT EXISTS (SELECT 1 FROM @seatInput) THROW 50012,N'Chọn ít nhất một ghế.',1;
        IF EXISTS (SELECT 1 FROM @seatInput i WHERE NOT EXISTS (
            SELECT 1 FROM dbo.cd_seat a WHERE a.code COLLATE Latin1_General_100_BIN2=i.code AND DATALENGTH(i.code)=4
        )) THROW 50012,N'Mã ghế không hợp lệ.',1;
        IF EXISTS (
            SELECT 1 FROM @seatInput i JOIN dbo.cd_ticket t ON t.show_id=@show AND i.code=t.seat_code
        ) THROW 50012,N'Một trong các ghế đã được đặt. Hãy chọn lại.',1;

        DECLARE @tickets table(code varchar(3) PRIMARY KEY, price int NOT NULL);
        INSERT @tickets SELECT a.code,dbo.cd_api_SeatPrice(a.kind,CONVERT(date,@start))
        FROM dbo.cd_seat a WHERE EXISTS (SELECT 1 FROM @seatInput i WHERE i.code=a.code);

        -- Kiểm tra số lượng món với tồn kho hiện tại và lấy đơn giá trực tiếp từ danh mục.
        DECLARE @foodInput table(product_id int PRIMARY KEY, quantity int NOT NULL);
        INSERT @foodInput SELECT id,quantity FROM OPENJSON(@food) WITH(id int,quantity int);
        IF EXISTS (
            SELECT 1 FROM @foodInput i LEFT JOIN dbo.cd_product p ON p.id=i.product_id
            WHERE p.id IS NULL OR i.quantity<=0 OR i.quantity>p.stock
        ) THROW 50012,N'Món đã bị xóa hoặc số lượng còn lại không đủ.',1;
        DECLARE @items table(product_id int PRIMARY KEY, name nvarchar(150), quantity int, unit_price int);
        INSERT @items SELECT p.id,p.name,i.quantity,p.price FROM @foodInput i JOIN dbo.cd_product p ON p.id=i.product_id;

        SET @code=UPPER(TRIM(COALESCE(@code,'')) COLLATE Latin1_General_100_BIN2);
        DECLARE @percent int=0;
        IF @code<>''
        BEGIN
            SET @percent=(SELECT discount_rate FROM dbo.cd_discount WHERE code=@code
                AND (public_for_customers=1 OR @employee=1));
            IF @percent IS NULL THROW 50012,N'Mã giảm giá không hợp lệ cho tài khoản này.',1;
        END;

        -- Tính tiền vé, tiền món, số tiền được giảm và số tiền phải trả.
        DECLARE @ticketTotal bigint=(SELECT SUM(CONVERT(bigint,price)) FROM @tickets);
        DECLARE @foodTotal bigint=(SELECT COALESCE(SUM(CONVERT(bigint,quantity)*unit_price),0) FROM @items);
        DECLARE @discount bigint=FLOOR(((CONVERT(decimal(38,0),@ticketTotal)+@foodTotal)*@percent+50)/100);
        DECLARE @subtotal bigint=@ticketTotal+@foodTotal-@discount;
        DECLARE @available bigint=0,@earned bigint=0,@spent bigint=0;
        -- Một điểm đổi được một đồng. Tích 10% số tiền sau mã giảm giá, làm tròn xuống.
        IF @customer IS NOT NULL
        BEGIN
            IF @employee IS NULL THROW 50011,N'Đăng nhập để dùng điểm khách hàng thân thiết.',1;
            IF @loyalty IS NULL OR @loyalty NOT IN ('EARN','SPEND')
                THROW 50012,N'Chọn tích điểm hoặc sử dụng điểm.',1;
            SET @available=(SELECT points FROM dbo.cd_loyalty_balance WHERE id=@customer);
            IF @available IS NULL THROW 50012,N'Khách hàng không còn trong danh sách.',1;
            IF @loyalty='EARN'
                SET @earned=@subtotal/10;
            ELSE
            BEGIN
                IF @available=0 THROW 50012,N'Khách hàng chưa có điểm khả dụng.',1;
                -- Kiểm tra số điểm người dùng nhập và trừ đúng số đó.
                SET @pointsRequested=NULLIF(TRIM(@pointsRequested),N'');
                SET @spent=TRY_CONVERT(bigint,@pointsRequested);
                IF @spent IS NULL OR @spent<=0 OR @pointsRequested COLLATE Latin1_General_100_BIN2 LIKE N'%[^0-9]%'
                    THROW 50012,N'Nhập số điểm muốn sử dụng bằng số nguyên lớn hơn 0.',1;
                IF @spent>@available THROW 50012,N'Số điểm muốn dùng vượt quá điểm hiện có.',1;
                IF @spent>@subtotal THROW 50012,N'Số điểm muốn dùng vượt quá số tiền phải trả.',1;
            END;
        END
        ELSE IF @loyalty IS NOT NULL
            THROW 50012,N'Xác nhận số điện thoại khách hàng trước.',1;
        DECLARE @total bigint=@subtotal-@spent;
        -- Tạo mã đối chiếu báo giá để phát hiện chi tiết hoặc ưu đãi thay đổi trước khi thanh toán.
        DECLARE @ticketJson nvarchar(max)=(SELECT code,price FROM @tickets ORDER BY code FOR JSON PATH);
        DECLARE @foodJson nvarchar(max)=(SELECT product_id,name,quantity,unit_price FROM @items ORDER BY product_id FOR JSON PATH);
        DECLARE @version varchar(64)=CONVERT(varchar(64),HASHBYTES('SHA2_256',
            CONCAT(@code,N':',@percent,N':',@ticketJson,N':',@foodJson,N':',
                @customer,N':',@loyalty,N':',@available,N':',@earned,N':',@spent)),2);

        -- Nhánh báo giá trả dữ liệu để hiển thị. Nhánh thanh toán kiểm tra lại và ghi dữ liệu.
        IF @account IS NULL
        BEGIN
            SELECT @version AS signature,@code AS discount_code,@percent AS discount_percent,@ticketTotal AS ticket_total,
                @foodTotal AS food_total,@discount AS discount,@total AS total,
                @available AS points_available,@earned AS points_earned,@spent AS points_spent;
            SELECT code,price FROM @tickets ORDER BY code;
            SELECT product_id,name,quantity,unit_price,CONVERT(bigint,quantity)*unit_price AS line_total
            FROM @items ORDER BY product_id;
        END
        ELSE
        BEGIN
            IF @total>0 AND NOT EXISTS (SELECT 1 FROM dbo.cd_settings WHERE id=1 AND qr_image IS NOT NULL)
                THROW 50012,N'Quản trị viên cần tải ảnh QR thanh toán trong Tính năng khác.',1;
            IF @signature IS NULL OR @signature<>@version
                THROW 50012,N'Giá, ưu đãi hoặc điểm đã thay đổi. Hãy kiểm tra lại trước khi thanh toán.',1;
            -- Ghi hóa đơn, giữ ghế, trừ tồn kho và lưu giá món trong một giao dịch.
            -- discount_amount gồm cả mã giảm giá và tiền trừ từ điểm. Bảng điểm lưu phần đã dùng riêng.
            INSERT dbo.cd_order(account_id,show_id,paid_at,ticket_total,food_total,discount_code,discount_percent,discount_amount,total)
            VALUES(@account,@show,CONVERT(datetime2(0),@now),@ticketTotal,@foodTotal,NULLIF(@code,''),@percent,@discount+@spent,@total);
            DECLARE @order int=CONVERT(int,SCOPE_IDENTITY());
            IF @customer IS NOT NULL
                INSERT dbo.cd_loyalty_order(order_id,customer_id,earned,spent) VALUES(@order,@customer,@earned,@spent);
            INSERT dbo.cd_ticket(order_id,show_id,seat_code,price) SELECT @order,@show,code,price FROM @tickets;
            UPDATE p SET stock=p.stock-i.quantity FROM dbo.cd_product p JOIN @items i ON i.product_id=p.id;
            INSERT dbo.cd_order_product(order_id,product_id,name,quantity,price)
            SELECT @order,product_id,name,quantity,unit_price FROM @items;
            SELECT @order AS id;
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- ===== Mã giảm giá, dịch vụ và tồn kho =====
-- Đọc các mã giảm giá và tỷ lệ giảm để hiển thị danh sách.
CREATE OR ALTER PROCEDURE dbo.cd_api_Discounts @actor int
AS
BEGIN
    SET NOCOUNT ON;
    DECLARE @employee bit;
    SELECT @employee=CASE WHEN admin=1 OR staff=1 THEN 1 ELSE 0 END
    FROM dbo.cd_account WHERE id=@actor AND deleted_at IS NULL;
    IF @employee IS NULL THROW 50012,N'Tài khoản không còn hoạt động.',1;
    SELECT code,discount_rate,public_for_customers FROM dbo.cd_discount
    WHERE @employee=1 OR public_for_customers=1 ORDER BY code;
END;
GO

-- Đọc danh sách dịch vụ, mô tả, tồn kho và đơn giá.
CREATE OR ALTER PROCEDURE dbo.cd_api_Products
AS
BEGIN
    SET NOCOUNT ON;
    SELECT id,name,description,stock,price FROM dbo.cd_product ORDER BY id DESC;
END;
GO

-- Kiểm tra mẫu mã và tỷ lệ giảm. Khi sửa, đối chiếu giá trị cũ để phát hiện thay đổi đồng thời.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveDiscount
    @actor int, @oldCode varchar(40), @oldRate int, @code varchar(40), @rate int,
    @public bit=0, @oldPublic bit=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF @code='' OR @code COLLATE Latin1_General_100_BIN2 LIKE '%[^A-Z0-9_-]%'
            OR @code COLLATE Latin1_General_100_BIN2 NOT LIKE '%[A-Z]%' OR @rate NOT BETWEEN 10 AND 100
            THROW 50012,N'Mã phải có chữ A–Z viết hoa, có thể kèm số, dấu gạch ngang hoặc gạch dưới. Mức giảm từ 10% đến 100%.',1;
        IF (@oldCode IS NULL OR @oldCode COLLATE Latin1_General_100_BIN2<>@code)
            AND EXISTS (SELECT 1 FROM dbo.cd_discount WHERE code=@code)
            THROW 50012,N'Mã đã tồn tại.',1;
        IF @oldCode IS NULL
            INSERT dbo.cd_discount(code,discount_rate,public_for_customers) VALUES(@code,@rate,@public);
        ELSE
        BEGIN
            UPDATE dbo.cd_discount SET code=@code,discount_rate=@rate,public_for_customers=@public
            WHERE code=@oldCode AND discount_rate=@oldRate
                AND (@oldPublic IS NULL OR public_for_customers=@oldPublic);
            IF @@ROWCOUNT<>1 THROW 50012,N'Mã đã thay đổi. Hãy mở lại danh sách.',1;
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Xóa mã giảm giá sau khi kiểm tra quyền quản lý. Hóa đơn cũ giữ thông tin giảm giá đã ghi.
CREATE OR ALTER PROCEDURE dbo.cd_api_DeleteDiscount
    @actor int, @code varchar(40)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        DELETE dbo.cd_discount WHERE code=@code;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Thêm hoặc sửa dịch vụ. Khi sửa, đối chiếu tên, mô tả, tồn kho và đơn giá đã đọc.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveProduct
    @actor int, @id int, @name nvarchar(150), @description nvarchar(500), @stock int, @price int,
    @oldStock int, @oldPrice int, @oldName nvarchar(150), @oldDescription nvarchar(500)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF NULLIF(TRIM(@name),N'') IS NULL OR @stock<0 OR @price NOT BETWEEN 0 AND 100000000
            THROW 50012,N'Tên món, giá hoặc số lượng không hợp lệ.',1;
        IF @id IS NULL
            INSERT dbo.cd_product(name,description,stock,price) VALUES(@name,@description,@stock,@price);
        ELSE
        BEGIN
            UPDATE dbo.cd_product SET name=@name,description=@description,stock=@stock,price=@price
            WHERE id=@id AND stock=@oldStock AND price=@oldPrice AND name=@oldName AND description=@oldDescription;
            IF @@ROWCOUNT<>1 THROW 50012,N'Dữ liệu món đã thay đổi. Hãy tải lại danh sách.',1;
        END;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Xóa món khỏi danh mục. Chi tiết hóa đơn đã lưu vẫn giữ tên, số lượng và đơn giá lúc bán.
CREATE OR ALTER PROCEDURE dbo.cd_api_DeleteProduct
    @actor int, @id int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        DELETE dbo.cd_product WHERE id=@id;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Cho quản lý và thu ngân sửa tồn kho. Chỉ ghi khi số lượng cũ vẫn khớp với dữ liệu đã đọc.
CREATE OR ALTER PROCEDURE dbo.cd_api_SetProductStock
    @actor int, @id int, @previous int, @stock int
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        IF NOT EXISTS (
            SELECT 1 FROM dbo.cd_account WHERE id=@actor AND deleted_at IS NULL AND (admin=1 OR staff=1)
        ) THROW 50011,N'Tài khoản không có quyền sửa số lượng.',1;
        IF @stock<0 THROW 50012,N'Số lượng phải từ 0 trở lên.',1;
        UPDATE dbo.cd_product SET stock=@stock WHERE id=@id AND stock=@previous;
        IF @@ROWCOUNT<>1 THROW 50012,N'Số lượng đã thay đổi. Hãy mở lại danh sách dịch vụ.',1;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- ===== Tra cứu hóa đơn và thống kê doanh thu =====
-- Hóa đơn sau khi ghép suất chiếu, phim và điểm đã dùng. Giữ hóa đơn hủy để đối soát.
CREATE OR ALTER VIEW dbo.vw_TongHopHoaDon
AS
    SELECT o.id,s.movie_id,m.title,o.paid_at,o.ticket_total,o.food_total,
           o.discount_amount-COALESCE(l.spent,0) AS discount_amount,
           COALESCE(l.spent,0) AS points_spent,o.total,o.cancelled_at
    FROM dbo.cd_order o JOIN dbo.cd_show s ON s.id=o.show_id JOIN dbo.cd_movie m ON m.id=s.movie_id
    LEFT JOIN dbo.cd_loyalty_order l ON l.order_id=o.id;
GO

-- Mỗi dòng là một ngày thanh toán. Loại hóa đơn đã hủy khỏi tiền và số hóa đơn hợp lệ.
CREATE OR ALTER VIEW dbo.vw_DoanhThuTheoNgay
AS
    SELECT CONVERT(date,paid_at) AS paid_day,COUNT_BIG(*) AS valid_orders,
           SUM(ticket_total) AS tickets,SUM(food_total) AS food,
           SUM(discount_amount) AS discounts,SUM(points_spent) AS points_spent,SUM(total) AS net
    FROM dbo.vw_TongHopHoaDon
    WHERE cancelled_at IS NULL
    GROUP BY CONVERT(date,paid_at);
GO

-- Bộ chọn phim chỉ nhận các phim đang chiếu.
CREATE OR ALTER PROCEDURE dbo.cd_api_RevenueMovies @actor int
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    SELECT id,title FROM dbo.cd_movie WHERE status='NOW' ORDER BY title,id;
END;
GO

-- Tính khoảng theo thời điểm thanh toán. Mốc kết thúc là đầu ngày kế tiếp và không tính vào báo cáo.
CREATE OR ALTER PROCEDURE dbo.cd_api_RevenueScope
    @mode varchar(8), @movie int, @anchor date,
    @start date OUTPUT, @until date OUTPUT
AS
BEGIN
    SET NOCOUNT ON;
    SET @start=NULL;
    SET @until=NULL;
    IF @mode='ALL' RETURN;
    IF @mode='MOVIE'
    BEGIN
        IF NOT EXISTS (SELECT 1 FROM dbo.cd_movie WHERE id=@movie AND status='NOW')
            THROW 50012,N'Chọn một phim đang chiếu để xem doanh thu.',1;
        RETURN;
    END;
    IF @mode IS NULL OR @mode NOT IN ('DAY','WEEK','MONTH')
        THROW 50012,N'Phạm vi doanh thu không hợp lệ.',1;

    SET @anchor=COALESCE(@anchor,CONVERT(date,SYSDATETIME()));
    DECLARE @span int=1;
    SET @start=@anchor;
    IF @mode='WEEK'
    BEGIN
        DECLARE @offset int=((DATEDIFF(day,CONVERT(date,'19000101',112),@anchor)%7)+7)%7;
        SET @start=DATEADD(day,-@offset,@anchor);
        SET @span=7;
    END;
    IF @mode='MONTH'
    BEGIN
        SET @start=DATEFROMPARTS(YEAR(@anchor),MONTH(@anchor),1);
        SET @span=DAY(EOMONTH(@anchor));
    END;
    IF DATEDIFF(day,@start,CONVERT(date,'99991231',112))>=@span
        SET @until=DATEADD(day,@span,@start);
END;
GO

-- Lấy tối đa 500 hóa đơn trong phạm vi báo cáo. Hóa đơn đã hủy vẫn xuất hiện để đối soát.
CREATE OR ALTER PROCEDURE dbo.cd_api_Invoices
    @actor int, @title nvarchar(200)=N'', @day date=NULL, @hour int=-1, @minute int=-1,
    @mode varchar(8)='ALL', @movie int=NULL, @anchor date=NULL
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    DECLARE @start date,@until date;
    EXEC dbo.cd_api_RevenueScope @mode,@movie,@anchor,@start OUTPUT,@until OUTPUT;
    SELECT TOP (500) o.id,o.title,o.paid_at,o.ticket_total,o.food_total,
        o.discount_amount,o.points_spent,o.total,o.cancelled_at
    FROM dbo.vw_TongHopHoaDon o
    WHERE (@mode<>'MOVIE' OR o.movie_id=@movie)
        AND (@start IS NULL OR o.paid_at>=@start) AND (@until IS NULL OR o.paid_at<@until)
        AND (@title=N'' OR CHARINDEX(@title,o.title COLLATE Latin1_General_100_CI_AI)>0)
        AND (@day IS NULL OR CAST(o.paid_at AS date)=@day)
        AND (@hour<0 OR DATEPART(hour,o.paid_at)=@hour)
        AND (@minute<0 OR DATEPART(minute,o.paid_at)=@minute)
    ORDER BY o.id DESC;
END;
GO

-- Lịch sử mua hàng tra theo tài khoản đã thanh toán, gồm cả hóa đơn đã hủy.
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.cd_order')
               AND name=N'cd_order_account_history')
    CREATE INDEX cd_order_account_history ON dbo.cd_order(account_id,paid_at DESC,id DESC);
GO

CREATE OR ALTER PROCEDURE dbo.cd_api_CustomerPurchases @actor int, @order int=NULL
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT EXISTS (SELECT 1 FROM dbo.cd_account
                   WHERE id=@actor AND deleted_at IS NULL AND admin=0 AND staff=0)
        THROW 50011,N'Chỉ tài khoản khách đang hoạt động được xem lịch sử mua hàng.',1;

    IF @order IS NULL
    BEGIN
        SELECT o.id,m.title,o.paid_at,s.starts_at,o.total,o.cancelled_at
        FROM dbo.cd_order o JOIN dbo.cd_show s ON s.id=o.show_id JOIN dbo.cd_movie m ON m.id=s.movie_id
        WHERE o.account_id=@actor
        ORDER BY o.paid_at DESC,o.id DESC;
        RETURN;
    END;

    -- Kiểm tra chủ sở hữu trong cả hai tập kết quả, kể cả khi gọi trực tiếp với mã hóa đơn.
    SELECT o.id,o.title,o.paid_at,s.starts_at,s.room_id,o.cancelled_at,
           sale.discount_code,o.ticket_total,o.food_total,o.discount_amount,o.points_spent,
           COALESCE(l.earned,0) AS points_earned,o.total,
           CASE WHEN o.cancelled_at IS NULL THEN seats.codes END AS seats
    FROM dbo.cd_order sale JOIN dbo.vw_TongHopHoaDon o ON o.id=sale.id
    JOIN dbo.cd_show s ON s.id=sale.show_id
    LEFT JOIN dbo.cd_loyalty_order l ON l.order_id=sale.id
    OUTER APPLY (
        SELECT STRING_AGG(seat_code,', ') WITHIN GROUP (ORDER BY seat_code) AS codes
        FROM dbo.cd_ticket WHERE order_id=sale.id AND show_id=sale.show_id
    ) seats
    WHERE sale.account_id=@actor AND sale.id=@order;
    IF @@ROWCOUNT<>1 THROW 50012,N'Không tìm thấy hóa đơn trong lịch sử mua hàng của bạn.',1;

    SELECT p.name,p.quantity,p.price,CONVERT(bigint,p.quantity)*p.price AS line_total
    FROM dbo.cd_order_product p JOIN dbo.cd_order o ON o.id=p.order_id
    WHERE p.order_id=@order AND o.account_id=@actor
    ORDER BY p.name,p.product_id;
END;
GO

-- Tổng hợp vé, dịch vụ và các khoản tiền trên cùng phạm vi. Chỉ hóa đơn còn hiệu lực được tính tiền.
CREATE OR ALTER PROCEDURE dbo.cd_api_Revenue
    @actor int, @mode varchar(8)='ALL', @movie int=NULL, @anchor date=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        DECLARE @start date,@until date;
        EXEC dbo.cd_api_RevenueScope @mode,@movie,@anchor,@start OUTPUT,@until OUTPUT;

        SELECT o.id,o.movie_id,o.cancelled_at,o.ticket_total,o.food_total,o.discount_amount,o.points_spent,o.total
        INTO #report_orders
        FROM dbo.vw_TongHopHoaDon o
        WHERE (@mode<>'MOVIE' OR o.movie_id=@movie)
            AND (@start IS NULL OR o.paid_at>=@start) AND (@until IS NULL OR o.paid_at<@until);

        SELECT m.title,COUNT_BIG(*) units,SUM(CONVERT(bigint,t.price)) revenue
        FROM #report_orders o JOIN dbo.cd_ticket t ON t.order_id=o.id
        JOIN dbo.cd_movie m ON m.id=o.movie_id
        WHERE o.cancelled_at IS NULL
        GROUP BY m.id,m.title ORDER BY revenue DESC,m.title;

        SELECT i.name,SUM(CONVERT(bigint,i.quantity)) units,SUM(CONVERT(bigint,i.quantity)*i.price) revenue
        FROM #report_orders o JOIN dbo.cd_order_product i ON i.order_id=o.id
        WHERE o.cancelled_at IS NULL GROUP BY i.product_id,i.name ORDER BY revenue DESC,i.name;

        EXEC dbo.cd_api_Invoices @actor,@mode=@mode,@movie=@movie,@anchor=@anchor;
        DECLARE @end date=CASE WHEN @start IS NULL THEN NULL
            WHEN @until IS NULL THEN CONVERT(date,'99991231',112) ELSE DATEADD(day,-1,@until) END;
        DECLARE @orders bigint=(SELECT COUNT_BIG(*) FROM #report_orders);
        IF @mode='DAY'
            SELECT @orders AS orders,COALESCE(MAX(d.tickets),0) AS tickets,COALESCE(MAX(d.food),0) AS food,
                COALESCE(MAX(d.discounts),0) AS discounts,COALESCE(MAX(d.points_spent),0) AS points_spent,
                COALESCE(MAX(d.net),0) AS net,@start AS period_start,@end AS period_end
            FROM dbo.vw_DoanhThuTheoNgay d WHERE d.paid_day=@start;
        ELSE
            SELECT @orders AS orders,COALESCE(SUM(o.ticket_total),0) AS tickets,
                COALESCE(SUM(o.food_total),0) AS food,COALESCE(SUM(o.discount_amount),0) AS discounts,
                COALESCE(SUM(o.points_spent),0) AS points_spent,COALESCE(SUM(o.total),0) AS net,
                @start AS period_start,@end AS period_end
            FROM #report_orders o WHERE o.cancelled_at IS NULL;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE() <> 0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Kiểm tra giờ và phòng đang chọn có trong khoảng trống, rồi trả về giờ kết thúc dự kiến.
CREATE OR ALTER PROCEDURE dbo.cd_api_PreviewSlot
    @actor int, @movie int, @duration int, @room int, @starts datetime2(0),
    @original nvarchar(max), @draft nvarchar(max), @now datetime2(3) = NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET @now=COALESCE(@now,SYSDATETIME());
    EXEC dbo.cd_api_RequireAdmin @actor;
    DECLARE @day date=CONVERT(date,@starts);
    DECLARE @startMinute int=DATEPART(hour,@starts)*60+DATEPART(minute,@starts);
    DECLARE @ranges table(day date, room_id int, first_minute int, last_minute int);
    INSERT @ranges EXEC dbo.cd_api_Availability @movie,@duration,@day,@day,@original,@draft,@now;
    IF NOT EXISTS (SELECT 1 FROM @ranges WHERE room_id=@room AND @startMinute BETWEEN first_minute AND last_minute)
        THROW 50012,N'Giờ này không còn trống. Hãy chọn một giờ được đề xuất.',1;
    SELECT DATEADD(minute,@duration+15,@starts) AS ends_at,DATEADD(minute,10,@starts) AS booking_cutoff;
END;
GO

-- ===== Hồ sơ nhân viên và lịch làm việc theo tuần =====
IF OBJECT_ID(N'dbo.cd_employee_role',N'U') IS NULL
    CREATE TABLE dbo.cd_employee_role (
        code varchar(12) PRIMARY KEY,
        name nvarchar(40) NOT NULL,
        sort_order tinyint NOT NULL
    );
GO

-- Danh mục cố định dùng cho form nhân viên. Chạy lại script không tạo bản ghi trùng.
INSERT dbo.cd_employee_role(code,name,sort_order)
SELECT roles.code,roles.name,roles.sort_order
FROM (VALUES ('TECH',N'Kĩ thuật',1),('CASHIER',N'Thu ngân',2),
             ('CLEAN',N'Vệ sinh',3),('MANAGER',N'Quản lý',4)) roles(code,name,sort_order)
WHERE NOT EXISTS (SELECT 1 FROM dbo.cd_employee_role r WHERE r.code=roles.code);
GO

-- Hồ sơ nhân viên độc lập với tài khoản đăng nhập vào ứng dụng.
IF OBJECT_ID(N'dbo.cd_employee',N'U') IS NULL
    CREATE TABLE dbo.cd_employee (
        id int IDENTITY PRIMARY KEY,
        name nvarchar(120) NOT NULL,
        birth_date date NOT NULL,
        phone varchar(15) NOT NULL,
        email nvarchar(254) NOT NULL,
        role_code varchar(12) NOT NULL REFERENCES dbo.cd_employee_role(code)
    );
GO

-- Mốc giờ được biểu diễn bằng số phút từ 00:00. Mốc 1440 là 00:00 của ngày hôm sau.
IF OBJECT_ID(N'dbo.cd_shift_type',N'U') IS NULL
    CREATE TABLE dbo.cd_shift_type (
        code varchar(12) PRIMARY KEY,
        name nvarchar(40) NOT NULL,
        start_minute smallint NOT NULL,
        end_minute smallint NOT NULL,
        break_minutes smallint NOT NULL,
        sort_order tinyint NOT NULL,
        CONSTRAINT cd_shift_type_times CHECK (
            start_minute>=0 AND end_minute BETWEEN start_minute AND 1440
            AND break_minutes BETWEEN 0 AND end_minute-start_minute)
    );
GO

-- Ca hành chính có một giờ nghỉ trưa; các ca ghép chạy liên tiếp.
INSERT dbo.cd_shift_type(code,name,start_minute,end_minute,break_minutes,sort_order)
SELECT shifts.code,shifts.name,shifts.start_minute,shifts.end_minute,shifts.break_minutes,shifts.sort_order
FROM (VALUES ('MORNING',N'Sáng',390,720,0,1),
             ('AFTERNOON',N'Chiều',720,1080,0,2),
             ('EVENING',N'Tối',1080,1440,0,3),
             ('MORN_AFT',N'Sáng – chiều',390,1080,0,4),
             ('AFT_EVE',N'Chiều – tối',720,1440,0,5),
             ('OFFICE',N'Hành chính',480,1020,60,6),
             ('OFF',N'Nghỉ',0,0,0,7)) shifts(code,name,start_minute,end_minute,break_minutes,sort_order)
WHERE NOT EXISTS (SELECT 1 FROM dbo.cd_shift_type t WHERE t.code=shifts.code);
GO

-- Một nhân viên có tối đa một ca mỗi ngày, kể cả ngày nghỉ và ca ghép.
IF OBJECT_ID(N'dbo.cd_employee_shift',N'U') IS NULL
    CREATE TABLE dbo.cd_employee_shift (
        employee_id int NOT NULL REFERENCES dbo.cd_employee(id),
        work_day date NOT NULL,
        shift_code varchar(12) NOT NULL REFERENCES dbo.cd_shift_type(code),
        overtime_end smallint NULL CHECK (overtime_end BETWEEN 0 AND 2879),
        CONSTRAINT cd_employee_shift_pk PRIMARY KEY CLUSTERED(employee_id,work_day)
    );
GO

-- Tìm theo một phần tên, lọc theo chức vụ và xếp nhân viên theo từng nhóm chức vụ.
CREATE OR ALTER PROCEDURE dbo.cd_api_Employees
    @actor int, @name nvarchar(120) = N'', @role varchar(12) = ''
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    -- Chuẩn hóa cả Đ/đ để người dùng tìm được tên khi gõ không dấu.
    SET @name=TRANSLATE(TRIM(COALESCE(@name,N'')) COLLATE Latin1_General_100_BIN2,N'Đđ',N'Dd');
    SET @role=COALESCE(@role,'');
    SELECT e.id,e.name,e.birth_date,e.phone,e.email,r.name AS role_name
    FROM dbo.cd_employee e JOIN dbo.cd_employee_role r ON r.code=e.role_code
    WHERE (@role='' OR e.role_code=@role)
        AND (@name=N'' OR CHARINDEX(@name,TRANSLATE(e.name COLLATE Latin1_General_100_BIN2,N'Đđ',N'Dd')
                COLLATE Latin1_General_100_CI_AI)>0)
    ORDER BY r.sort_order,e.name COLLATE Vietnamese_100_CI_AI,e.id;
    SELECT code,name FROM dbo.cd_employee_role ORDER BY sort_order;
END;
GO

-- Kiểm tra hồ sơ trong SQL, gồm ngày sinh, thông tin liên hệ và chức vụ.
CREATE OR ALTER PROCEDURE dbo.cd_api_AddEmployee
    @actor int, @name nvarchar(max), @birth nvarchar(32),
    @rawPhone nvarchar(80), @email nvarchar(max), @role varchar(12)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_RequireAdmin @actor;
        SET @name=NULLIF(TRIM(@name),N'');
        SET @email=NULLIF(TRIM(@email),N'');
        SET @birth=TRIM(@birth);
        DECLARE @birthDate date=TRY_CONVERT(date,@birth,103);
        DECLARE @phone varchar(15)=dbo.cd_api_NormalizePhone(@rawPhone);
        IF @name IS NULL OR DATALENGTH(@name)>240
            THROW 50012,N'Nhập họ tên nhân viên từ 1 đến 120 ký tự.',1;
        IF @birthDate IS NULL OR @birth<>CONVERT(char(10),@birthDate,103) OR @birthDate>CONVERT(date,SYSDATETIME())
            THROW 50012,N'Nhập ngày sinh hợp lệ theo dạng dd/MM/yyyy.',1;
        IF @phone IS NULL THROW 50012,N'Số điện thoại không hợp lệ.',1;
        IF @email IS NULL OR DATALENGTH(@email)>508 OR @email NOT LIKE N'%_@_%._%'
            OR @email LIKE N'% %' OR LEN(@email)-LEN(REPLACE(@email,N'@',N''))<>1
            THROW 50012,N'Nhập email hợp lệ.',1;
        IF NOT EXISTS (SELECT 1 FROM dbo.cd_employee_role WHERE code=@role)
            THROW 50012,N'Chọn chức vụ nhân viên.',1;
        INSERT dbo.cd_employee(name,birth_date,phone,email,role_code)
        VALUES(@name,@birthDate,@phone,@email,@role);
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Đọc bảy ngày từ thứ Hai đến Chủ nhật và cộng giờ của từng nhân viên ngay trong SQL.
CREATE OR ALTER PROCEDURE dbo.cd_api_EmployeeWeek @actor int, @anchor date = NULL
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    SET @anchor=COALESCE(@anchor,CONVERT(date,SYSDATETIME()));
    DECLARE @offset int=((DATEDIFF(day,CONVERT(date,'19000101',112),@anchor)%7)+7)%7;
    DECLARE @monday date=DATEADD(day,-@offset,@anchor);
    SELECT @monday AS week_start,DATEADD(day,6,@monday) AS week_end;
    SELECT code,name,start_minute,end_minute,break_minutes FROM dbo.cd_shift_type ORDER BY sort_order;

    SELECT e.id AS employee_id,e.name,e.role_code,r.name AS role_name,d.day_index,
           DATEADD(day,d.day_index,@monday) AS work_day,a.shift_code,t.name AS shift_name,
           t.end_minute AS scheduled_end,a.overtime_end,hours.extra_minutes,
           SUM(hours.regular_minutes) OVER (PARTITION BY e.id) AS week_regular_minutes,
           SUM(hours.work_minutes) OVER (PARTITION BY e.id) AS week_minutes,
           SUM(hours.extra_minutes) OVER (PARTITION BY e.id) AS week_extra_minutes
    FROM dbo.cd_employee e
    JOIN dbo.cd_employee_role r ON r.code=e.role_code
    CROSS JOIN (VALUES (0),(1),(2),(3),(4),(5),(6)) d(day_index)
    LEFT JOIN dbo.cd_employee_shift a ON a.employee_id=e.id AND a.work_day=DATEADD(day,d.day_index,@monday)
    LEFT JOIN dbo.cd_shift_type t ON t.code=a.shift_code
    CROSS APPLY (VALUES (COALESCE(a.overtime_end,t.end_minute))) finish(end_minute)
    CROSS APPLY (VALUES (
        COALESCE(t.end_minute-t.start_minute-t.break_minutes,0),
        COALESCE(finish.end_minute-t.start_minute-t.break_minutes,0),
        COALESCE(finish.end_minute-t.end_minute,0)
    )) hours(regular_minutes,work_minutes,extra_minutes)
    ORDER BY e.name,e.id,d.day_index;
END;
GO

-- Ghi một ô lịch. Giờ nhập là giờ kết thúc thực tế, còn giờ tăng ca được lấy từ chênh lệch với ca chuẩn.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveEmployeeShift
    @actor int, @employee int, @day date, @shift varchar(12),
    @actualFinish nvarchar(32) = N'', @nextDay bit = 0,
    @oldShift varchar(12) = '', @oldFinish int = -1
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRANSACTION;
        EXEC dbo.cd_api_WriteLock;
        EXEC dbo.cd_api_RequireAdmin @actor;
        IF NOT EXISTS (SELECT 1 FROM dbo.cd_employee WHERE id=@employee)
            THROW 50012,N'Nhân viên không có trong danh sách.',1;
        IF @day IS NULL OR @day NOT BETWEEN CONVERT(date,'00010102',112) AND CONVERT(date,'99991230',112)
            THROW 50012,N'Ngày làm việc không hợp lệ.',1;
        DECLARE @start int,@end int;
        SELECT @start=start_minute,@end=end_minute FROM dbo.cd_shift_type WHERE code=@shift;
        IF @start IS NULL THROW 50012,N'Chọn một loại ca hợp lệ.',1;

        DECLARE @savedShift varchar(12)='',@savedFinish int=-1;
        SELECT @savedShift=shift_code,@savedFinish=COALESCE(overtime_end,-1)
        FROM dbo.cd_employee_shift WHERE employee_id=@employee AND work_day=@day;
        IF @savedShift<>@oldShift OR @savedFinish<>@oldFinish
            THROW 50012,N'Ca đã được thay đổi. Hãy tải lại tuần trước khi sửa.',1;

        SET @actualFinish=REPLACE(LOWER(TRIM(COALESCE(@actualFinish,N''))),N'h',N':');
        DECLARE @actual int=NULL;
        IF @actualFinish<>N''
        BEGIN
            IF @shift='OFF' THROW 50012,N'Ca nghỉ không có giờ tăng ca.',1;
            DECLARE @time time(0)=TRY_CONVERT(time(0),@actualFinish);
            IF @time IS NULL OR (@actualFinish COLLATE Latin1_General_100_BIN2 NOT LIKE N'[0-9]:[0-9][0-9]'
                AND @actualFinish COLLATE Latin1_General_100_BIN2 NOT LIKE N'[0-9][0-9]:[0-9][0-9]')
                THROW 50012,N'Nhập giờ kết thúc theo dạng HH:mm, ví dụ 01:30 hoặc 1h30.',1;
            SET @actual=DATEPART(hour,@time)*60+DATEPART(minute,@time);
            IF @nextDay=1 OR (@end=1440 AND @actual<@start) SET @actual=@actual+1440;
            IF @actual<@end THROW 50012,N'Giờ kết thúc tăng ca phải từ giờ kết thúc ca chuẩn trở đi.',1;
            IF @actual=@end SET @actual=NULL;
        END;

        -- So sánh khoảng giờ thực tế với ca liền kề để tránh xếp một người làm hai ca chồng nhau.
        IF @shift<>'OFF' AND EXISTS (
            SELECT 1
            FROM dbo.cd_employee_shift s JOIN dbo.cd_shift_type t ON t.code=s.shift_code
            CROSS APPLY (VALUES(DATEDIFF(day,@day,s.work_day)*1440)) relative(base_minute)
            WHERE s.employee_id=@employee AND s.work_day BETWEEN DATEADD(day,-1,@day) AND DATEADD(day,1,@day)
                AND s.work_day<>@day AND s.shift_code<>'OFF'
                AND relative.base_minute+t.start_minute<COALESCE(@actual,@end)
                AND relative.base_minute+COALESCE(s.overtime_end,t.end_minute)>@start
        ) THROW 50012,N'Giờ làm chồng với ca của nhân viên ở ngày liền kề.',1;

        IF @savedShift=''
            INSERT dbo.cd_employee_shift(employee_id,work_day,shift_code,overtime_end) VALUES(@employee,@day,@shift,@actual);
        ELSE
            UPDATE dbo.cd_employee_shift SET shift_code=@shift,overtime_end=@actual
            WHERE employee_id=@employee AND work_day=@day;
        COMMIT TRANSACTION;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
        THROW;
    END CATCH;
END;
GO

-- Cập nhật riêng tăng ca của một ca làm đã lưu. Bỏ trống giờ để xóa tăng ca.
CREATE OR ALTER PROCEDURE dbo.cd_api_SaveEmployeeOvertime
    @actor int, @employee int, @day date, @shift varchar(12),
    @actualFinish nvarchar(32), @nextDay bit, @oldFinish int
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    IF @shift IS NULL OR @shift IN ('','OFF')
        THROW 50012,N'Cần xếp ca làm trước khi nhập tăng ca.',1;

    -- Dùng chung quy tắc tính giờ, kiểm tra ca chồng nhau và phát hiện dữ liệu đã thay đổi.
    EXEC dbo.cd_api_SaveEmployeeShift @actor,@employee,@day,@shift,@actualFinish,@nextDay,@shift,@oldFinish;
END;
GO

-- ===== Lịch sử hủy hóa đơn, đổi giá dịch vụ và xếp ca =====
-- Giữ tên và số tiền tại thời điểm phát sinh, kể cả khi danh mục được sửa về sau.
IF OBJECT_ID(N'dbo.cd_order_cancel_history',N'U') IS NULL
    CREATE TABLE dbo.cd_order_cancel_history (
        id bigint IDENTITY PRIMARY KEY,
        order_id int NOT NULL,
        movie_id int NOT NULL,
        title nvarchar(200) NOT NULL,
        paid_at datetime2(0) NOT NULL,
        cancelled_at datetime2(0) NOT NULL,
        total bigint NOT NULL
    );
GO

-- Chỉ ghi khi hóa đơn chuyển từ còn hiệu lực sang đã hủy.
CREATE OR ALTER TRIGGER dbo.trg_cd_order_cancel_history ON dbo.cd_order
AFTER UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(cancelled_at) RETURN;
    INSERT dbo.cd_order_cancel_history(order_id,movie_id,title,paid_at,cancelled_at,total)
    SELECT i.id,s.movie_id,m.title,i.paid_at,i.cancelled_at,d.total
    FROM inserted i JOIN deleted d ON d.id=i.id
    JOIN dbo.cd_show s ON s.id=i.show_id JOIN dbo.cd_movie m ON m.id=s.movie_id
    WHERE d.cancelled_at IS NULL AND i.cancelled_at IS NOT NULL;
END;
GO

IF OBJECT_ID(N'dbo.cd_product_price_history',N'U') IS NULL
    CREATE TABLE dbo.cd_product_price_history (
        id bigint IDENTITY PRIMARY KEY,
        product_id int NOT NULL,
        product_name nvarchar(150) NOT NULL,
        old_price int NOT NULL,
        new_price int NOT NULL,
        changed_at datetime2(0) NOT NULL
    );
GO

-- Cập nhật kho hoặc lưu giá cũ không tạo bản ghi lịch sử giá.
CREATE OR ALTER TRIGGER dbo.trg_cd_product_price_history ON dbo.cd_product
AFTER UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(price) RETURN;
    INSERT dbo.cd_product_price_history(product_id,product_name,old_price,new_price,changed_at)
    SELECT i.id,i.name,d.price,i.price,SYSDATETIME()
    FROM inserted i JOIN deleted d ON d.id=i.id
    WHERE i.price<>d.price;
END;
GO

IF OBJECT_ID(N'dbo.cd_employee_shift_history',N'U') IS NULL
    CREATE TABLE dbo.cd_employee_shift_history (
        id bigint IDENTITY PRIMARY KEY,
        employee_id int NOT NULL,
        employee_name nvarchar(120) NOT NULL,
        work_day date NOT NULL,
        old_shift nvarchar(40) NULL,
        new_shift nvarchar(40) NOT NULL,
        old_finish smallint NULL,
        new_finish smallint NULL,
        changed_at datetime2(0) NOT NULL
    );
GO

-- Ghi cả khi mới phân ca, đổi loại ca, đổi giờ hoặc bỏ tăng ca.
CREATE OR ALTER TRIGGER dbo.trg_cd_employee_shift_history ON dbo.cd_employee_shift
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    INSERT dbo.cd_employee_shift_history(employee_id,employee_name,work_day,old_shift,new_shift,
        old_finish,new_finish,changed_at)
    SELECT i.employee_id,e.name,i.work_day,prior.name,current_shift.name,
           COALESCE(d.overtime_end,prior.end_minute),COALESCE(i.overtime_end,current_shift.end_minute),SYSDATETIME()
    FROM inserted i
    LEFT JOIN deleted d ON d.employee_id=i.employee_id AND d.work_day=i.work_day
    JOIN dbo.cd_employee e ON e.id=i.employee_id
    JOIN dbo.cd_shift_type current_shift ON current_shift.code=i.shift_code
    LEFT JOIN dbo.cd_shift_type prior ON prior.code=d.shift_code
    WHERE d.employee_id IS NULL OR d.shift_code<>i.shift_code
        OR COALESCE(d.overtime_end,-1)<>COALESCE(i.overtime_end,-1);
END;
GO

-- Lịch sử hủy dùng phạm vi phim hoặc ngày thanh toán đang mở ở trang doanh thu.
CREATE OR ALTER PROCEDURE dbo.cd_api_OrderCancelHistory
    @actor int, @mode varchar(8)='ALL', @movie int=NULL, @anchor date=NULL
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    DECLARE @start date,@until date;
    EXEC dbo.cd_api_RevenueScope @mode,@movie,@anchor,@start OUTPUT,@until OUTPUT;
    SELECT TOP (500) order_id,title,paid_at,cancelled_at,total FROM dbo.cd_order_cancel_history
    WHERE (@mode<>'MOVIE' OR movie_id=@movie)
        AND (@start IS NULL OR paid_at>=@start) AND (@until IS NULL OR paid_at<@until)
    ORDER BY id DESC;
END;
GO

CREATE OR ALTER PROCEDURE dbo.cd_api_ProductPriceHistory @actor int
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    SELECT TOP (500) product_name,old_price,new_price,changed_at
    FROM dbo.cd_product_price_history ORDER BY id DESC;
END;
GO

CREATE OR ALTER PROCEDURE dbo.cd_api_EmployeeShiftHistory @actor int, @monday date
AS
BEGIN
    SET NOCOUNT ON;
    EXEC dbo.cd_api_RequireAdmin @actor;
    SELECT TOP (500) employee_name,work_day,old_shift,new_shift,old_finish,new_finish,changed_at
    FROM dbo.cd_employee_shift_history
    WHERE DATEDIFF(day,@monday,work_day) BETWEEN 0 AND 6
    ORDER BY id DESC;
END;
GO

-- ===== Phiên bản bộ thủ tục =====
-- Trả về phiên bản thủ tục nghiệp vụ để ứng dụng nhận biết khi cần cập nhật bộ thủ tục.
CREATE OR ALTER PROCEDURE dbo.cd_api_BusinessVersion
AS
BEGIN
    SET NOCOUNT ON;
    SELECT 19 AS version;
END;
GO

