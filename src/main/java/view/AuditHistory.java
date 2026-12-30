package view;

import model.Row;
import java.awt.BorderLayout;
import java.awt.Window;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import static view.Ui.*;

final class AuditHistory {
    private AuditHistory() {}

    static void orders(Window owner,List<Row> rows) {
        JTable table=table("Hóa đơn","Tên phim","Thanh toán lúc","Hủy lúc","Số tiền đã thu");
        table.getColumnModel().getColumn(1).setPreferredWidth(230);
        for (Row row:rows) {
            tableRow(table,"#"+row.i("order_id"),row.s("title"),row.time("paid_at").format(STAMP),
                row.time("cancelled_at").format(STAMP),money(row.l("total")));
        }
        show(owner,"Lịch sử hủy hóa đơn",table);
    }

    static void products(Window owner,List<Row> rows) {
        JTable table=table("Dịch vụ","Giá cũ","Giá mới","Thời điểm đổi");
        table.getColumnModel().getColumn(0).setPreferredWidth(230);
        for (Row row:rows) {
            tableRow(table,row.s("product_name"),money(row.i("old_price")),money(row.i("new_price")),
                row.time("changed_at").format(STAMP));
        }
        show(owner,"Lịch sử đổi giá",table);
    }

    static void shifts(Window owner,List<Row> rows) {
        JTable table=table("Nhân viên","Ngày làm","Ca cũ","Ca mới","Kết thúc cũ","Kết thúc mới","Lưu lúc");
        table.getColumnModel().getColumn(0).setPreferredWidth(170);
        table.getColumnModel().getColumn(6).setPreferredWidth(135);
        for (Row row:rows) {
            tableRow(table,row.s("employee_name"),row.date("work_day").format(DATE),
                row.s("old_shift"),row.s("new_shift"),finish(row,"old_finish","old_shift"),
                finish(row,"new_finish","new_shift"),row.time("changed_at").format(STAMP));
        }
        show(owner,"Lịch sử thay đổi ca",table);
    }

    private static String finish(Row row,String field,String shift) {
        if (row.missing(field) || "Nghỉ".equals(row.s(shift))) return "";
        int minutes=row.i(field);
        return String.format(Locale.ROOT,"%02d:%02d",(minutes/60)%24,minutes%60)
            +(minutes>=1440 ? " hôm sau" : "");
    }

    private static void show(Window owner,String title,JTable table) {
        JPanel content=panel(new BorderLayout(0,8),WHITE);
        content.add(scroll(table),BorderLayout.CENTER);
        if (table.getRowCount()==0) {
            content.add(label("Chưa có lịch sử trong phạm vi đang xem.",14,MUTED,false),BorderLayout.NORTH);
        }
        JPanel footer=row(WHITE);
        content.add(footer,BorderLayout.SOUTH);
        JDialog dialog=dialog(owner,title,content,850,440);
        footer.add(button("Đóng",false,dialog,dialog::dispose));
        dialog.setVisible(true);
    }
}
