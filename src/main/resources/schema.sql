SET XACT_ABORT ON;
DECLARE @lock int;
EXEC @lock = sys.sp_getapplock @Resource=N'CineDesk-schema-v1', @LockMode=N'Exclusive', @LockOwner=N'Transaction', @LockTimeout=10000;
IF @lock < 0 THROW 50001, N'Không thể khóa cơ sở dữ liệu để cài đặt.', 1;
IF OBJECT_ID(N'dbo.cd_settings', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.cd_account (
        id int IDENTITY PRIMARY KEY, name nvarchar(120) NOT NULL,
        username nvarchar(60) COLLATE Latin1_General_100_CI_AS NOT NULL UNIQUE,
        password_hash varchar(200) NOT NULL, email nvarchar(254) NOT NULL,
        phone varchar(25) NOT NULL, admin bit NOT NULL DEFAULT 0,
        staff bit NOT NULL CONSTRAINT cd_account_staff_default DEFAULT 0,
        deleted_at datetime2(0) NULL,
        CONSTRAINT cd_account_roles CHECK (admin=0 OR staff=0)
    );

    CREATE TABLE dbo.cd_movie (
        id int IDENTITY PRIMARY KEY, title nvarchar(200) NOT NULL, synopsis nvarchar(max) NOT NULL,
        director nvarchar(150) NOT NULL, cast_names nvarchar(4000) NOT NULL,
        genres nvarchar(350) NOT NULL, rating varchar(3) NOT NULL CHECK (rating IN ('P','K','T13','T16','T18')),
        minutes int NOT NULL CHECK (minutes BETWEEN 1 AND 1005),
        language nvarchar(90) NOT NULL, release_date date NOT NULL, trailer nvarchar(1000) NOT NULL,
        poster varbinary(max) NULL, status varchar(10) NOT NULL DEFAULT 'UPCOMING'
            CHECK (status IN ('UPCOMING','NOW','PRESALE'))
    );

    CREATE TABLE dbo.cd_room (id int PRIMARY KEY CHECK (id BETWEEN 1 AND 5));
    INSERT INTO dbo.cd_room(id) VALUES (1),(2),(3),(4),(5);
    CREATE TABLE dbo.cd_seat (
        code varchar(3) PRIMARY KEY, kind varchar(8) NOT NULL CHECK (kind IN ('STANDARD','VIP','PAIR'))
    );
    WITH rows(letter) AS (SELECT letter FROM (VALUES ('A'),('B'),('C'),('D'),('E'),('F'),('G'),('H')) r(letter)),
    cols(n) AS (SELECT n FROM (VALUES (1),(2),(3),(4),(5),(6),(7),(8),(9)) c(n))
    INSERT INTO dbo.cd_seat(code,kind)
    SELECT CONCAT(letter,n), CASE WHEN letter='H' THEN 'PAIR' WHEN letter BETWEEN 'D' AND 'G' THEN 'VIP' ELSE 'STANDARD' END
    FROM rows CROSS JOIN cols WHERE letter<>'H' OR n<=5;

    CREATE TABLE dbo.cd_show (
        id int IDENTITY PRIMARY KEY, movie_id int NOT NULL REFERENCES dbo.cd_movie(id),
        room_id int NOT NULL REFERENCES dbo.cd_room(id), starts_at datetime2(0) NOT NULL,
        ends_at datetime2(0) NOT NULL, locked bit NOT NULL DEFAULT 0,
        booking_override bit NOT NULL CONSTRAINT cd_show_booking_override_default DEFAULT 0,
        CONSTRAINT cd_show_valid_times CHECK (ends_at > starts_at),
        CONSTRAINT cd_unique_room_start UNIQUE(room_id, starts_at)
    );
    CREATE INDEX cd_show_movie ON dbo.cd_show(movie_id,starts_at);

    CREATE TABLE dbo.cd_discount (
        code varchar(40) COLLATE Latin1_General_100_BIN2 PRIMARY KEY,
        discount_rate int NOT NULL CHECK (discount_rate BETWEEN 10 AND 100)
    );
    CREATE TABLE dbo.cd_product (
        id int IDENTITY PRIMARY KEY, name nvarchar(150) NOT NULL, description nvarchar(500) NOT NULL,
        stock int NOT NULL CHECK (stock>=0), price int NOT NULL CHECK (price BETWEEN 0 AND 100000000)
    );
    CREATE TABLE dbo.cd_order (
        id int IDENTITY PRIMARY KEY, account_id int NOT NULL REFERENCES dbo.cd_account(id),
        show_id int NOT NULL REFERENCES dbo.cd_show(id), paid_at datetime2(0) NOT NULL, cancelled_at datetime2(0) NULL,
        ticket_total bigint NOT NULL CHECK (ticket_total>=0), food_total bigint NOT NULL CHECK (food_total>=0),
        discount_code varchar(40) NULL, discount_percent int NOT NULL CHECK (discount_percent BETWEEN 0 AND 100),
        discount_amount bigint NOT NULL CHECK (discount_amount>=0), total bigint NOT NULL CHECK (total>=0),
        CONSTRAINT cd_order_show UNIQUE(id,show_id),
        CONSTRAINT cd_order_total CHECK (total=ticket_total+food_total-discount_amount)
    );
    CREATE TABLE dbo.cd_ticket (
        order_id int NOT NULL, show_id int NOT NULL, seat_code varchar(3) NOT NULL REFERENCES dbo.cd_seat(code),
        price int NOT NULL CHECK (price>=0),
        PRIMARY KEY(show_id,seat_code),
        FOREIGN KEY(order_id,show_id) REFERENCES dbo.cd_order(id,show_id)
    );
    CREATE TABLE dbo.cd_order_product (
        order_id int NOT NULL REFERENCES dbo.cd_order(id), product_id int NOT NULL,
        name nvarchar(150) NOT NULL, quantity int NOT NULL CHECK (quantity>0),
        price int NOT NULL CHECK (price>=0), PRIMARY KEY(order_id,product_id)
    );
    CREATE TABLE dbo.cd_banner (
        id int IDENTITY PRIMARY KEY,
        name nvarchar(260) NOT NULL,
        image_data varbinary(max) NOT NULL
    );
    CREATE TABLE dbo.cd_settings (
        id int PRIMARY KEY CHECK (id=1), qr_image varbinary(max) NULL
    );
    INSERT INTO dbo.cd_settings(id) VALUES (1);
END;
