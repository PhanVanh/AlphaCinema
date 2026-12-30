package view;

import dao.AdminDAO;
import model.Row;

import java.awt.*;
import java.util.List;
import javax.swing.*;
import static view.Ui.*;
import static service.CinemaService.require;

final class AdminPages {
    private final MainFrame desk;
    private final AdminDAO dao;
    AdminPages(MainFrame desk, AdminDAO dao) { this.desk=desk; this.dao=dao; }

    void discounts() throws Exception {
        List<Row> rows=dao.discounts(desk.user);
        JTable table=table("Mã giảm giá","Mức giảm","Đối tượng áp dụng");
        for (Row entry:rows) tableRow(table,entry.s("code"),entry.i("discount_rate")+"%",
            entry.b("public_for_customers") ? "Toàn bộ khách hàng" : "Thu ngân");
        JPanel buttons=row(BG);
        if (!desk.user.admin()) {
            if (desk.user.customer()) table.removeColumn(table.getColumn("Đối tượng áp dụng"));
            desk.page("Mã giảm giá",scroll(table),null);
            return;
        }
        buttons.add(button("Thêm mã",true,desk.frame,() -> discountForm(null)));
        buttons.add(button("Sửa",false,desk.frame,() -> discountForm(rows.get(selected(table)))));
        buttons.add(button("Xóa",false,desk.frame,() -> {
            Row entry=rows.get(selected(table));
            if (confirm(desk.frame,"Xóa mã","Xóa mã "+entry.s("code")+"?","Xóa")) {
                dao.deleteDiscount(desk.user,entry.s("code"));
                discounts();
            }
        }));
        desk.page("Mã giảm giá",scroll(table),buttons);
    }

    private void discountForm(Row current) {
        JTextField code=new JTextField(current==null?"":current.s("code"),20);
        JSpinner percent=new JSpinner(new SpinnerNumberModel(current==null?10:current.i("discount_rate"),10,100,1));
        JPanel root=panel(new BorderLayout(0,14),WHITE);
        JComboBox<String> audience=new JComboBox<>(new String[]{"Thu ngân","Toàn bộ khách hàng"});
        if (current!=null && current.b("public_for_customers")) audience.setSelectedIndex(1);
        root.add(form("Mã viết hoa",code,"Mức giảm (%)",percent,"Đối tượng áp dụng",audience),BorderLayout.CENTER);
        JPanel footer=row(WHITE);
        root.add(footer,BorderLayout.SOUTH);
        JDialog d=dialog(desk.frame,current==null?"Thêm mã":"Sửa mã",root,500,245);
        footer.add(button("Lưu",true,d,() -> {
            String value=required(code,40,"mã giảm giá");
            percent.commitEdit();
            int amount=(int)percent.getValue();
            dao.saveDiscount(desk.user,current,value,amount,audience.getSelectedIndex()==1);
            d.dispose();
            discounts();
        }));
        d.setVisible(true);
    }

    void products() throws Exception {
        List<Row> rows=dao.products();
        JTable table=table("Món hoặc combo","Còn lại","Giá bán","Mô tả");
        table.getColumnModel().getColumn(3).setPreferredWidth(300);
        for (Row entry:rows) tableRow(table,entry.s("name"),entry.i("stock"),money(entry.i("price")),entry.s("description"));
        JPanel buttons=row(BG);
        if (!desk.user.admin()) {
            if (desk.user.staff()) {
                buttons.add(button("Sửa số lượng",true,desk.frame,() -> stockForm(rows.get(selected(table)))));
            }
            desk.page("Dịch vụ",scroll(table),buttons);
            return;
        }
        buttons.add(button("Thêm món",true,desk.frame,() -> productForm(null)));
        buttons.add(button("Lịch sử đổi giá",false,desk.frame,() ->
            AuditHistory.products(desk.frame,dao.productPriceHistory(desk.user))));
        buttons.add(button("Sửa",false,desk.frame,() -> productForm(rows.get(selected(table)))));
        buttons.add(button("Xóa",false,desk.frame,() -> {
            Row entry=rows.get(selected(table));
            if (confirm(desk.frame,"Xóa món","Xóa "+entry.s("name")+" khỏi thực đơn?","Xóa")) {
                dao.deleteProduct(desk.user,entry.i("id"));
                products();
            }
        }));
        desk.page("Dịch vụ",scroll(table),buttons);
    }

    private void stockForm(Row item) {
        JSpinner stock = new JSpinner(new SpinnerNumberModel(item.i("stock"),0,Integer.MAX_VALUE,1));
        JPanel root = panel(new BorderLayout(0,10),WHITE);
        root.add(form("Món hoặc combo",label(item.s("name"),14,INK,true),
            "Số lượng hiện có",stock),BorderLayout.CENTER);
        JPanel actions = row(WHITE);
        root.add(actions,BorderLayout.SOUTH);
        JDialog d = dialog(desk.frame,"Sửa số lượng",root,460,190);
        actions.add(button("Lưu",true,d,() -> {
            stock.commitEdit();
            dao.updateProductStock(desk.user,item.i("id"),item.i("stock"),(Integer)stock.getValue());
            d.dispose();
            products();
        }));
        d.setVisible(true);
    }

    private void productForm(Row current) {
        JTextField name=new JTextField(current==null?"":current.s("name"),25);
        JTextField desc=new JTextField(current==null?"":current.s("description"),25);
        JSpinner stock=new JSpinner(new SpinnerNumberModel(current==null?0:current.i("stock"),0,Integer.MAX_VALUE,1));
        JSpinner price=new JSpinner(new SpinnerNumberModel(current==null?0:current.i("price"),0,100000000,1000));
        JPanel root=panel(new BorderLayout(0,12),WHITE);
        root.add(form("Tên món/combo",name,"Số lượng hiện có",stock,"Mô tả",desc,"Giá bán (₫)",price),BorderLayout.CENTER);
        JPanel footer=row(WHITE);
        root.add(footer,BorderLayout.SOUTH);
        JDialog d=dialog(desk.frame,current==null?"Thêm món/combo":"Sửa món/combo",root,550,285);
        footer.add(button("Lưu",true,d,() -> {
            String title=required(name,150,"tên món/combo");
            String description=text(desc,500);
            stock.commitEdit();
            price.commitEdit();
            int count=(int)stock.getValue(), value=(int)price.getValue();
            dao.saveProduct(desk.user,current,title,description,count,value);
            d.dispose();
            products();
        }));
        d.setVisible(true);
    }

    void reports() throws Exception {
        new RevenuePage(desk,dao).show();
    }
}

