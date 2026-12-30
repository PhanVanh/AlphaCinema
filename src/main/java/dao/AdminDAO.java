package dao;

import java.sql.JDBCType;
import java.time.LocalDate;
import java.util.List;
import model.Row;
import model.User;

public final class AdminDAO {
    public record Report(List<Row> tickets, List<Row> services, List<Row> invoices, Row totals) {}
    public enum RevenueMode { ALL, MOVIE, DAY, WEEK, MONTH }
    public record RevenueScope(RevenueMode mode,Integer movie,LocalDate anchor) {
        public static RevenueScope all() { return new RevenueScope(RevenueMode.ALL,null,null); }
    }
    private final Jdbc db;

    public AdminDAO(Jdbc db) {
        this.db = db;
    }

    public List<Row> discounts(User actor) throws Exception {
        return db.call("Discounts",actor.id()).get(0);
    }

    public List<Row> products() throws Exception {
        return db.call("Products").get(0);
    }

    public void deleteDiscount(User actor, String code) throws Exception {
        db.call("DeleteDiscount",actor.id(),code);
    }

    public void saveDiscount(User actor, Row current, String code, int rate) throws Exception {
        saveDiscount(actor,current,code,rate,false);
    }

    public void saveDiscount(User actor,Row current,String code,int rate,boolean forCustomers) throws Exception {
        db.call("SaveDiscount",actor.id(),current==null ? null : current.s("code"),
            current==null ? null : current.i("discount_rate"),code,rate,forCustomers,
            current==null ? JDBCType.BIT : current.b("public_for_customers"));
    }

    public void deleteProduct(User actor, int id) throws Exception {
        db.call("DeleteProduct",actor.id(),id);
    }

    public void updateProductStock(User actor, int productId, int previousStock, int stock) throws Exception {
        db.call("SetProductStock",actor.id(),productId,previousStock,stock);
    }

    public void saveProduct(User actor, Row current, String title, String description, int stock, int price) throws Exception {
        db.call("SaveProduct",actor.id(),current == null ? null : current.i("id"),
            title,description,stock,price,current == null ? null : current.i("stock"),
            current == null ? null : current.i("price"),current == null ? null : current.s("name"),
            current == null ? null : current.s("description"));
    }

    public List<Row> findInvoices(User actor, String title, LocalDate date, int hour, int minute) throws Exception {
        return findInvoices(actor,title,date,hour,minute,RevenueScope.all());
    }

    public List<Row> findInvoices(User actor,String title,LocalDate date,int hour,int minute,RevenueScope scope)
            throws Exception {
        return db.call("Invoices",actor.id(),title,sqlDate(date),hour,minute,scope.mode().name(),
            scope.movie()==null ? JDBCType.INTEGER : scope.movie(),sqlDate(scope.anchor())).get(0);
    }

    public List<Row> revenueMovies(User actor) throws Exception {
        return db.call("RevenueMovies",actor.id()).get(0);
    }

    public Report report(User actor) throws Exception {
        return report(actor,RevenueScope.all());
    }

    public Report report(User actor,RevenueScope scope) throws Exception {
        var result = db.call("Revenue",actor.id(),scope.mode().name(),
            scope.movie()==null ? JDBCType.INTEGER : scope.movie(),sqlDate(scope.anchor()));
        return new Report(result.get(0),result.get(1),result.get(2),result.get(3).get(0));
    }

    public List<Row> orderCancelHistory(User actor,RevenueScope scope) throws Exception {
        return db.call("OrderCancelHistory",actor.id(),scope.mode().name(),
            scope.movie()==null ? JDBCType.INTEGER : scope.movie(),sqlDate(scope.anchor())).get(0);
    }

    public List<Row> productPriceHistory(User actor) throws Exception {
        return db.call("ProductPriceHistory",actor.id()).get(0);
    }

    private static Object sqlDate(LocalDate date) {
        return date==null ? JDBCType.DATE : date;
    }
}

