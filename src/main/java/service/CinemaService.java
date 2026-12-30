package service;

import dao.Jdbc;
import model.*;
import util.Passwords;
import java.sql.JDBCType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

// Truyền tham số cho các thủ tục SQL Server và chuyển kết quả thành đối tượng cho giao diện.
public final class CinemaService {
    public static final String UPCOMING = "UPCOMING", NOW = "NOW", PRESALE = "PRESALE";
    private static final java.time.format.DateTimeFormatter SQL_TIME =
        java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
    private final Jdbc db;

    public CinemaService(Jdbc db) {
        this.db = db;
    }

    private List<Row> run(String procedure, Object... params) throws Exception {
        return db.call(procedure,params).get(0);
    }

    public void ensureDefaultAdmin() throws Exception {
        if (run("NeedsAdmin").get(0).b("needed")) {
            db.call("EnsureAdmin",Passwords.hash(new char[]{'1'}));
        }
    }

    public void createAccount(User actor, String name, String username, char[] password,
            String email, String phone, boolean admin) throws Exception {
        db.call("SaveAccount",actor.id(),null,name,username,email,phone,admin,hash(password));
    }

    public List<Row> accounts(User actor) throws Exception {
        return run("Accounts",actor.id());
    }

    public void editAccount(User actor, int id, String name, String username, String email,
            String phone, boolean admin, boolean staff) throws Exception {
        require(admin != staff,"Chọn chức vụ Thu ngân hoặc Quản lý.");
        db.call("SaveAccount",actor.id(),id,name,username,email,phone,admin,null);
    }

    public void resetAccountPassword(User actor, int id, char[] password) throws Exception {
        db.call("ResetPassword",actor.id(),id,hash(password));
    }

    public void deleteAccount(User actor, int id) throws Exception {
        db.call("DeleteAccount",actor.id(),id);
    }

    // Kiểm tra PBKDF2 bằng thư viện Java để tương thích với mật khẩu đã lưu.
    public User login(String username, char[] password) throws Exception {
        var accounts = run("LoginAccount",username);
        require(!accounts.isEmpty() && Passwords.verify(password,accounts.get(0).s("password_hash")),
            "Sai tên đăng nhập hoặc mật khẩu.");
        Row account = accounts.get(0);
        return new User(account.i("id"),account.s("name"),account.s("username"),
            account.b("admin"),account.b("staff"));
    }

    public void changePassword(User user, char[] oldPassword, char[] newPassword) throws Exception {
        var accounts = run("PasswordHash",user.id());
        require(!accounts.isEmpty(),"Tài khoản không còn hoạt động.");
        String previous = accounts.get(0).s("password_hash");
        require(Passwords.verify(oldPassword,previous),"Mật khẩu hiện tại không đúng.");
        db.call("ChangePassword",user.id(),previous,hash(newPassword));
    }

    private static String hash(char[] password) throws Exception {
        require(password.length > 0 && password.length <= 256,"Mật khẩu phải có từ 1 đến 256 ký tự.");
        return Passwords.hash(password);
    }

    public List<Row> banners() throws Exception {
        return run("Banners");
    }

    public void addBanners(User user, List<Map.Entry<String,byte[]>> images) throws Exception {
        db.tx(c -> {
            for (var image : images) Jdbc.call(c,"AddBanner",user.id(),image.getKey(),image.getValue());
            return null;
        });
    }

    public void deleteBanner(User actor, int id) throws Exception {
        db.call("DeleteBanner",actor.id(),id);
    }

    public List<Row> movies(String status) throws Exception {
        return run("Movies",status);
    }

    public byte[] movieDraft(User actor) throws Exception {
        var drafts = run("MovieDraft",actor.id());
        return drafts.isEmpty() ? null : drafts.get(0).image("draft_data");
    }

    public void saveMovieDraft(User actor, byte[] draft) throws Exception {
        db.call("SaveMovieDraft",actor.id(),draft);
    }

    public Row movieForEdit(int id) throws Exception {
        return run("Movie",id).get(0);
    }

    public void addMovie(User actor, String title, String plot, String director, String cast,
            String genres, String rating, int minutes, String language, LocalDate release,
            String trailer, byte[] poster) throws Exception {
        db.call("SaveMovie",actor.id(),null,title,plot,director,cast,genres,rating,minutes,language,release,trailer,poster);
    }

    public void updateMovie(User actor, int id, String title, String plot, String director, String cast,
            String genres, String rating, int minutes, String language, LocalDate release,
            String trailer, byte[] poster) throws Exception {
        db.call("SaveMovie",actor.id(),id,title,plot,director,cast,genres,rating,minutes,language,release,trailer,poster);
    }

    public void deleteMovie(User actor, int id) throws Exception {
        db.call("DeleteMovie",actor.id(),id);
    }

    public void changeStatus(User actor, int id, String status) throws Exception {
        db.call("SetMovieStatus",actor.id(),id,status);
    }

    public List<Slot> slots(int movie) throws Exception {
        return run("Slots",movie).stream().map(row -> new Slot(row.i("id"),row.i("movie_id"),
            row.i("room_id"),row.time("starts_at"),row.time("ends_at"),row.b("locked"),
            row.i("sold"),row.b("booking_override"),row.time("booking_cutoff"))).toList();
    }

    public record BookingShow(int id, int room, LocalDateTime start, LocalDate day,
            int freeSeats, boolean hasSales, boolean canBook, boolean locked, String status) {}

    public List<BookingShow> bookingShows(int movie) throws Exception {
        return run("BookingShows",movie).stream().map(row -> new BookingShow(
            row.i("id"),row.i("room_id"),row.time("starts_at"),row.date("show_day"),
            row.i("free_seats"),row.b("has_sales"),row.b("can_book"),row.b("is_locked"),
            row.s("booking_status"))).toList();
    }

    public record AvailableRange(LocalDate day, int room, Range range) {}

    public List<AvailableRange> availability(int movie, int duration, LocalDate first, LocalDate last,
            List<Slot> original, List<Slot> draft) throws Exception {
        String ids = slotIds(original);
        return run("Availability",movie,duration,first,last,ids,scheduleJson(draft))
            .stream().map(row -> new AvailableRange(row.date("day"),row.i("room_id"),
                new Range(row.i("first_minute"),row.i("last_minute")))).toList();
    }

    public Slot previewSlot(User actor, int movie, int duration, int room, LocalDateTime start,
            List<Slot> original, List<Slot> draft, Slot editing) throws Exception {
        Row timing = run("PreviewSlot",actor.id(),movie,duration,room,start,slotIds(original),
            scheduleJson(draft.stream().filter(slot -> slot != editing).toList())).get(0);
        return new Slot(editing == null ? 0 : editing.id(),movie,room,start,timing.time("ends_at"),
            editing != null && editing.locked(),0,editing != null && editing.bookingOverride(),timing.time("booking_cutoff"));
    }

    private static String slotIds(List<Slot> original) {
        return original.stream().map(slot -> Integer.toString(slot.id())).collect(Collectors.joining(",","[","]"));
    }

    public void saveSlots(User actor, int movie, int duration, List<Slot> original, List<Slot> draft,
            Set<LocalDate> days) throws Exception {
        String selectedDays = days.stream().map(LocalDate::toString).map(CinemaService::jsonString)
            .collect(Collectors.joining(",","[","]"));
        db.call("SaveSchedule",actor.id(),movie,duration,scheduleJson(original),scheduleJson(draft),
            selectedDays);
    }

    public void checkEditable(User actor, Slot slot) throws Exception {
        if (slot.id() != 0) {
            db.call("CheckEditableSlot",actor.id(),slot.movieId(),slot.id(),slot.room(),slot.start(),
                slot.locked(),slot.bookingOverride());
        }
    }

    public void toggleLock(User actor, int show) throws Exception {
        db.call("ToggleShowLock",actor.id(),show);
    }

    public List<Row> seatLayout(int show) throws Exception {
        return run("SeatPrices",show);
    }

    public Row seatPreview(int show, Set<String> seats) throws Exception {
        return run("SeatPreview",show,seatsJson(seats)).get(0);
    }

    public byte[] paymentQr(long total) throws Exception {
        return run("GetQr",total).get(0).image("qr_image");
    }

    public Map<String,Integer> seatPrices(int show) throws Exception {
        Map<String,Integer> prices = new HashMap<>();
        for (Row row : run("SeatPrices",show)) prices.put(row.s("code"),row.i("price"));
        return prices;
    }

    public Set<String> soldSeats(int show) throws Exception {
        return soldSeatOrders(show).keySet();
    }

    public Map<String,Integer> soldSeatOrders(int show) throws Exception {
        Map<String,Integer> orders = new TreeMap<>();
        for (Row row : run("SoldSeats",show)) orders.put(row.s("seat_code"),row.i("order_id"));
        return orders;
    }

    public Row cancelSelection(User actor, int show, Set<String> seats) throws Exception {
        return run("CancelSelection",actor.id(),show,seatsJson(seats)).get(0);
    }

    public void cancelTickets(User actor, int show, Map<String,Integer> selectedSeats) throws Exception {
        String selected = selectedSeats.entrySet().stream().map(e ->
            "{\"seat\":" + jsonString(e.getKey()) + ",\"invoice\":" + e.getValue() + "}")
            .collect(Collectors.joining(",","[","]"));
        db.call("CancelOrders",actor.id(),null,show,selected);
    }

    public void cancelInvoice(User actor, int order) throws Exception {
        db.call("CancelOrders",actor.id(),order);
    }

    public List<Row> products() throws Exception {
        return run("Products");
    }

    public void updateQr(User actor, byte[] image) throws Exception {
        db.call("SetQr",actor.id(),image);
    }

    public byte[] qr() throws Exception {
        return run("GetQr").get(0).image("qr_image");
    }

    public record EmployeeDirectory(List<Row> employees,List<Row> roles) {}

    public record EmployeeWeek(LocalDate start,LocalDate end,List<Row> shifts,List<Row> days) {}

    public EmployeeDirectory employees(User actor) throws Exception {
        return employees(actor,"","");
    }

    public EmployeeDirectory employees(User actor,String name,String role) throws Exception {
        var result=db.call("Employees",actor.id(),name,role);
        return new EmployeeDirectory(result.get(0),result.get(1));
    }

    public void addEmployee(User actor,String name,String birthDate,String phone,String email,String role) throws Exception {
        db.call("AddEmployee",actor.id(),name,birthDate,phone,email,role);
    }

    public EmployeeWeek employeeWeek(User actor,LocalDate anchor) throws Exception {
        var result=anchor==null ? db.call("EmployeeWeek",actor.id()) : db.call("EmployeeWeek",actor.id(),anchor);
        Row interval=result.get(0).get(0);
        return new EmployeeWeek(interval.date("week_start"),interval.date("week_end"),result.get(1),result.get(2));
    }

    public void saveEmployeeShift(User actor,int employee,LocalDate day,String shift,String finish,
            boolean nextDay,String priorShift,int priorFinish) throws Exception {
        db.call("SaveEmployeeShift",actor.id(),employee,day,shift,finish,nextDay,priorShift,priorFinish);
    }

    public void saveEmployeeOvertime(User actor,int employee,LocalDate day,String shift,String finish,
            boolean nextDay,int priorFinish) throws Exception {
        db.call("SaveEmployeeOvertime",actor.id(),employee,day,shift,finish,nextDay,priorFinish);
    }

    public List<Row> employeeShiftHistory(User actor,LocalDate monday) throws Exception {
        return run("EmployeeShiftHistory",actor.id(),monday);
    }

    public List<Row> loyaltyCustomers(User actor) throws Exception {
        return run("LoyaltyCustomers",actor.id());
    }

    public Optional<Row> loyaltyCustomer(User actor, String phone) throws Exception {
        return run("LoyaltyCustomer",actor.id(),phone).stream().findFirst();
    }

    public void registerCustomer(String name,String username,char[] password,String phone,String email) throws Exception {
        db.call("RegisterCustomerAccount",name,username,phone,email,hash(password));
    }

    public List<Row> customerPurchases(User user) throws Exception {
        return run("CustomerPurchases",user.id());
    }

    public record PurchaseDetails(Row invoice, List<Row> services) {}

    public PurchaseDetails customerPurchase(User user, int invoiceId) throws Exception {
        List<List<Row>> result=db.call("CustomerPurchases",user.id(),invoiceId);
        return new PurchaseDetails(result.get(0).get(0),result.get(1));
    }

    public Row customerAccount(User user) throws Exception {
        return run("CustomerAccount",user.id()).get(0);
    }

    public Row addLoyaltyCustomer(User actor, String name, String phone, String email) throws Exception {
        return addLoyaltyCustomer(actor,name,phone,email,"");
    }

    public Row addLoyaltyCustomer(User actor, String name, String phone, String email, String initialPoints)
            throws Exception {
        return run("AddLoyaltyCustomer",actor.id(),name,phone,email,initialPoints).get(0);
    }

    public void updateLoyaltyCustomer(User actor, Row customer, String name, String phone, String email)
            throws Exception {
        db.call("UpdateLoyaltyCustomer",actor.id(),customer.i("id"),customer.s("name"),customer.s("phone"),
            customer.s("email"),name,phone,email);
    }

    public void deleteLoyaltyCustomer(User actor, int customer) throws Exception {
        db.call("DeleteLoyaltyCustomer",actor.id(),customer);
    }

    public Quote quote(int show, Set<String> seats, Map<Integer,Integer> food, String code) throws Exception {
        return quote(null,show,seats,food,code,null);
    }

    public Quote quote(User actor, int show, Set<String> seats, Map<Integer,Integer> food, String code,
            Quote.Loyalty loyalty) throws Exception {
        var result = db.call("Booking",show,seatsJson(seats),foodJson(food),code,JDBCType.TIMESTAMP,
            JDBCType.INTEGER,JDBCType.VARCHAR,bookingCustomer(loyalty),
            loyalty==null ? JDBCType.VARCHAR : loyalty.mode().name(),
            actor==null ? JDBCType.INTEGER : actor.id(),loyalty==null ? "" : loyalty.requestedPoints());
        Row totals = result.get(0).get(0);
        return new Quote(
            result.get(1).stream().map(row -> new Ticket(row.s("code"),row.i("price"))).toList(),
            result.get(2).stream().map(row -> new Food(row.i("product_id"),row.s("name"),
                row.i("quantity"),row.i("unit_price"),row.l("line_total"))).toList(),
            totals.s("discount_code"),totals.i("discount_percent"),totals.l("ticket_total"),totals.l("food_total"),
            totals.l("discount"),totals.l("total"),totals.s("signature"),loyalty,
            totals.l("points_available"),totals.l("points_earned"),totals.l("points_spent"));
    }

    public int pay(User user, int show, Set<String> seats, Map<Integer,Integer> food, Quote expected) throws Exception {
        Quote.Loyalty loyalty = expected.loyalty();
        var result=loyalty == null
            ? run("Booking",show,seatsJson(seats),foodJson(food),expected.code(),JDBCType.TIMESTAMP,
                user.id(),expected.signature())
            : run("Booking",show,seatsJson(seats),foodJson(food),expected.code(),JDBCType.TIMESTAMP,
                user.id(),expected.signature(),bookingCustomer(loyalty),loyalty.mode().name(),
                JDBCType.INTEGER,loyalty.requestedPoints());
        return result.get(0).i("id");
    }

    private static Object bookingCustomer(Quote.Loyalty loyalty) {
        return loyalty==null || loyalty.customerId()==null ? JDBCType.INTEGER : loyalty.customerId();
    }

    private static String scheduleJson(List<Slot> slots) {
        return slots.stream().map(slot -> "{\"id\":" + slot.id() + ",\"room_id\":" + slot.room()
            + ",\"starts_at\":" + jsonString(slot.start().format(SQL_TIME)) + ",\"ends_at\":" + jsonString(slot.end().format(SQL_TIME))
            + ",\"locked\":" + (slot.locked() ? 1 : 0) + ",\"booking_override\":" + (slot.bookingOverride() ? 1 : 0) + "}")
            .collect(Collectors.joining(",","[","]"));
    }

    private static String seatsJson(Set<String> seats) {
        return seats.stream().map(CinemaService::jsonString).collect(Collectors.joining(",","[","]"));
    }

    private static String foodJson(Map<Integer,Integer> food) {
        return food.entrySet().stream().map(e -> "{\"id\":" + e.getKey() + ",\"quantity\":" + e.getValue() + "}")
            .collect(Collectors.joining(",","[","]"));
    }

    private static String jsonString(String value) {
        StringBuilder escaped = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') escaped.append('\\').append(c);
            else if (c < 32) escaped.append(String.format(Locale.ROOT,"\\u%04x",(int)c));
            else escaped.append(c);
        }
        return escaped.append('"').toString();
    }

    public static void require(boolean test, String message) {
        if (!test) throw new IllegalArgumentException(message);
    }
}

