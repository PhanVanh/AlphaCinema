# Alpha Cinema

Alpha Cinema là ứng dụng desktop quản lý rạp chiếu phim, viết bằng Java Swing và lưu dữ liệu trên Microsoft SQL Server. Ứng dụng hỗ trợ quy trình từ xếp lịch chiếu, bán vé và đồ ăn đến quản lý khách hàng, nhân viên và doanh thu.

## Chức năng

- Quản lý phim, phòng chiếu và lịch chiếu.
- Chọn ghế, đặt vé, bán đồ ăn và hủy giao dịch.
- Quản lý khách hàng thân thiết, khuyến mãi và tồn kho.
- Quản lý tài khoản, phân quyền và xếp ca làm việc cho nhân viên.
- Xem hóa đơn, báo cáo doanh thu và lịch sử thay đổi.

## Yêu cầu

- Windows, JDK 17 và Apache Maven. Có thể mở dự án Maven bằng Apache NetBeans.
- Microsoft SQL Server đang chạy và cho phép kết nối bằng tài khoản SQL Server.
- SQL Server Management Studio (SSMS) nếu muốn chạy script khởi tạo thủ công.

## Cài đặt và chạy

### 1. Cấu hình kết nối SQL Server

Mở [DBConnection.java](src/main/java/config/DBConnection.java). Đặt `SERVER` theo máy chủ và cổng SQL Server của bạn, rồi đặt `USER` theo tài khoản SQL Server trên máy. Cấu hình mặc định dùng máy chủ `localhost:1433` và cơ sở dữ liệu `CineDesk`.

Trong bản chạy trên máy, sửa dòng khai báo `PASSWORD` để đọc mật khẩu từ biến môi trường.

```java
private static final String PASSWORD = System.getenv("ALPHACINEMA_DB_PASSWORD");
```

Đặt biến `ALPHACINEMA_DB_PASSWORD` trong môi trường chạy ứng dụng. Nếu chạy từ NetBeans, đặt biến trong Windows rồi mở lại IDE để nhận cấu hình. Giữ mật khẩu thật bên ngoài mã nguồn.

### 2. Khởi tạo cơ sở dữ liệu

Khi kết nối lần đầu, ứng dụng có thể tạo cơ sở dữ liệu `CineDesk` cùng các bảng và thủ tục nếu tài khoản SQL Server có đủ quyền. Bạn cũng có thể mở và chạy toàn bộ [AlphaCinema-SQLServer.sql](AlphaCinema-SQLServer.sql) trong SSMS bằng tài khoản có quyền khởi tạo.

### 3. Mở ứng dụng

**NetBeans** · Chọn **File → Open Project**, mở thư mục chứa `pom.xml`, rồi chọn **Run Project**.

**PowerShell** · Mở terminal tại thư mục chứa `pom.xml` và chạy:

```powershell
mvn compile exec:java
```

Maven tải thư viện JDBC khi cần. Lớp khởi động là `view.LoginFrame`. Với cơ sở dữ liệu mới, ứng dụng khởi tạo tài khoản quản trị mặc định. Đổi mật khẩu tài khoản đó sau lần đăng nhập đầu tiên.

## Cấu trúc dự án

| Đường dẫn | Nội dung |
| --- | --- |
| `src/main/java/view/` | Màn hình Java Swing |
| `src/main/java/service/` | Luồng nghiệp vụ |
| `src/main/java/dao/` | Truy cập SQL Server |
| `src/main/java/model/` | Mô hình dữ liệu |
| `src/main/java/config/` | Cấu hình kết nối |
| `src/main/resources/` | Script tạo bảng và thủ tục SQL |
| `AlphaCinema-SQLServer.sql` | Script khởi tạo cơ sở dữ liệu bằng SSMS |
| `pom.xml` | Cấu hình build và thư viện Maven |
