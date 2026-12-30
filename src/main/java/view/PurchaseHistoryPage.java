package view;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.List;
import javax.swing.*;
import model.Row;
import static view.Ui.*;

final class PurchaseHistoryPage {
    private final MainFrame desk;

    PurchaseHistoryPage(MainFrame desk) {
        this.desk=desk;
    }

    void show() throws Exception {
        List<Row> purchases=desk.cinema.customerPurchases(desk.user);
        JPanel actions=row(BG);
        actions.add(button("Làm mới",false,desk.frame,this::show));
        if (purchases.isEmpty()) {
            JPanel empty=panel(new BorderLayout(),WHITE);
            empty.add(label("Bạn chưa có hóa đơn mua hàng.",15,MUTED,false),BorderLayout.NORTH);
            empty.setBorder(pad(16));
            desk.page("Lịch sử mua hàng",empty,actions);
            return;
        }

        JTable table=table("Hóa đơn","Tên phim","Thời điểm mua","Suất chiếu","Tổng tiền","Trạng thái");
        table.getColumnModel().getColumn(1).setPreferredWidth(240);
        for (Row invoice:purchases) {
            tableRow(table,"#"+invoice.i("id"),invoice.s("title"),invoice.time("paid_at").format(STAMP),
                invoice.time("starts_at").format(STAMP),money(invoice.l("total")),status(invoice));
        }
        JButton details=button("Xem hóa đơn",true,desk.frame,
            () -> showInvoice(purchases.get(selected(table)).i("id")));
        actions.add(details);
        table.getSelectionModel().addListSelectionListener(e -> details.setEnabled(table.getSelectedRow()>=0));
        table.setRowSelectionInterval(0,0);
        desk.page("Lịch sử mua hàng",scroll(table),actions);
    }

    private void showInvoice(int invoiceId) throws Exception {
        var details=desk.cinema.customerPurchase(desk.user,invoiceId);
        Row invoice=details.invoice();

        String seats=invoice.s("seats");
        if (!invoice.missing("cancelled_at")) seats="Đã được trả lại khi hủy";
        if (seats.isBlank()) seats="—";
        String discount=money(invoice.l("discount_amount"));
        if (!invoice.missing("discount_code")) discount+=" ("+invoice.s("discount_code")+")";

        JPanel top=panel(new BorderLayout(0,10),WHITE);
        top.add(label("Hóa đơn #"+invoiceId,24,INK,true),BorderLayout.NORTH);
        top.add(form("Tên phim",value(invoice.s("title")),
            "Thời điểm mua",value(invoice.time("paid_at").format(STAMP)),
            "Suất chiếu",value(invoice.time("starts_at").format(STAMP)+" · Phòng "+invoice.i("room_id")),
            "Ghế",value(seats),"Trạng thái",value(status(invoice))),BorderLayout.CENTER);

        JPanel items=panel(new BorderLayout(0,6),WHITE);
        items.add(label("Dịch vụ đi kèm",16,INK,true),BorderLayout.NORTH);
        if (details.services().isEmpty()) {
            items.add(label("Không có dịch vụ đi kèm.",14,MUTED,false),BorderLayout.CENTER);
        } else {
            JTable services=table("Dịch vụ","Số lượng","Đơn giá","Thành tiền");
            services.getColumnModel().getColumn(0).setPreferredWidth(210);
            for (Row item:details.services()) {
                tableRow(services,item.s("name"),item.i("quantity"),money(item.l("price")),money(item.l("line_total")));
            }
            JScrollPane serviceScroll=scroll(services);
            serviceScroll.setPreferredSize(new Dimension(0,24+35*Math.min(details.services().size(),4)));
            items.add(serviceScroll,BorderLayout.CENTER);
        }

        JPanel summary=panel(new BorderLayout(0,12),WHITE);
        summary.add(items,BorderLayout.NORTH);
        summary.add(form("Tiền vé",value(money(invoice.l("ticket_total"))),
            "Tiền dịch vụ",value(money(invoice.l("food_total"))),"Giảm giá",value(discount),
            "Trừ điểm",value(money(invoice.l("points_spent"))),
            "Điểm ghi nhận lúc mua",value(LoyaltyPage.points(invoice.l("points_earned"))),
            "Tổng hóa đơn",label(money(invoice.l("total")),16,ACCENT,true)),BorderLayout.SOUTH);
        JPanel receipt=panel(new BorderLayout(0,14),WHITE);
        receipt.add(top,BorderLayout.NORTH);
        receipt.add(summary,BorderLayout.CENTER);

        JPanel root=panel(new BorderLayout(0,10),WHITE);
        root.add(scroll(receipt),BorderLayout.CENTER);
        JPanel actions=row(WHITE);
        root.add(actions,BorderLayout.SOUTH);
        JDialog dialog=dialog(desk.frame,"Chi tiết hóa đơn",root,710,640);
        actions.add(button("Đóng",true,dialog,dialog::dispose));
        dialog.setVisible(true);
    }

    private static JLabel value(String text) {
        return label(text,14,INK,false);
    }

    private static String status(Row invoice) {
        return invoice.missing("cancelled_at") ? "Đã thanh toán" : "Đã hủy";
    }
}
