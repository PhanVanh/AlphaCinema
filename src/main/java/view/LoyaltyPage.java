package view;

import model.Row;
import java.awt.BorderLayout;
import java.awt.Window;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import static view.Ui.*;

final class LoyaltyPage {
    private final MainFrame desk;

    LoyaltyPage(MainFrame desk) {
        this.desk=desk;
    }

    void show() throws Exception {
        JTable customers=table("Tên khách hàng","Số điện thoại","Email","Điểm tích lũy");
        customers.getColumnModel().getColumn(0).setPreferredWidth(235);
        customers.getColumnModel().getColumn(2).setPreferredWidth(250);
        List<Row> registered=desk.cinema.loyaltyCustomers(desk.user);
        for (Row customer : registered) {
            tableRow(customers,customer.s("name"),customer.s("phone"),customer.s("email"),
                points(customer.l("points")));
        }
        JPanel actions=row(BG);
        actions.add(button("Làm mới",false,desk.frame,this::show));
        actions.add(button("Thêm khách hàng",true,desk.frame,() -> {
            if (createCustomer(desk,desk.frame,"") != null) show();
        }));
        JButton edit=button("Sửa thông tin",false,desk.frame,() -> {
            Row customer=registered.get(customers.convertRowIndexToModel(selected(customers)));
            if (customerForm(desk,desk.frame,customer.s("phone"),customer) != null) show();
        });
        JButton delete=button("Xóa khách hàng",false,desk.frame,() -> {
            Row customer=registered.get(customers.convertRowIndexToModel(selected(customers)));
            String confirmation="Xóa khách hàng "+customer.s("name")+" ("+customer.s("phone")+") khỏi danh sách?";
            if (confirm(desk.frame,"Xóa khách hàng",confirmation,"Xóa khách hàng")) {
                desk.cinema.deleteLoyaltyCustomer(desk.user,customer.i("id"));
                show();
            }
        });
        delete.setForeground(RED);
        actions.add(edit);
        actions.add(delete);
        edit.setEnabled(false);
        delete.setEnabled(false);
        customers.getSelectionModel().addListSelectionListener(e -> {
            boolean hasSelection=customers.getSelectedRow()>=0;
            edit.setEnabled(hasSelection);
            delete.setEnabled(hasSelection);
        });
        desk.page("Khách hàng thân thiết",scroll(customers),actions);
    }

    static Row createCustomer(MainFrame desk, Window owner, String initialPhone) {
        return customerForm(desk,owner,initialPhone,null);
    }

    static Row registerSelf(MainFrame desk,Row account) {
        return customerForm(desk,desk.frame,account.s("phone"),null,account);
    }

    private static Row customerForm(MainFrame desk,Window owner,String initialPhone,Row current) {
        return customerForm(desk,owner,initialPhone,current,null);
    }

    private static Row customerForm(MainFrame desk,Window owner,String initialPhone,Row current,Row account) {
        boolean adding=current==null;
        Row defaults=account==null ? current : account;
        JTextField name=new JTextField(defaults==null ? "" : defaults.s("name"),24);
        JTextField phone=new JTextField(initialPhone,24);
        phone.setEditable(account==null);
        JTextField email=new JTextField(defaults==null ? "" : defaults.s("email"),24);
        boolean canSetPoints=adding && desk.user.admin();
        JTextField initialPoints=new JTextField(24);
        initialPoints.setToolTipText("Để trống để khách bắt đầu với 0 điểm.");
        JPanel content=panel(new BorderLayout(0,10),WHITE);
        JPanel fields=canSetPoints
            ? form("Tên khách hàng",name,"Số điện thoại",phone,"Email (nếu có)",email,
                "Điểm tích lũy ban đầu",initialPoints)
            : form("Tên khách hàng",name,"Số điện thoại",phone,"Email (nếu có)",email);
        content.add(fields,BorderLayout.CENTER);
        JPanel actions=row(WHITE);
        content.add(actions,BorderLayout.SOUTH);
        String title=adding ? "Thêm khách hàng thân thiết" : "Sửa thông tin khách hàng";
        JDialog dialog=dialog(owner,title,content,520,canSetPoints ? 285 : 250);
        Row[] saved={null};
        JButton save=button("Lưu khách hàng",true,dialog,() -> {
            String phoneNumber=text(phone,80);
            if (adding) {
                saved[0]=desk.cinema.addLoyaltyCustomer(desk.user,name.getText(),phoneNumber,email.getText(),
                    canSetPoints ? initialPoints.getText() : "");
            } else {
                desk.cinema.updateLoyaltyCustomer(desk.user,current,name.getText(),phoneNumber,email.getText());
                saved[0]=current;
            }
            dialog.dispose();
        });
        actions.add(save);
        actions.add(button("Đóng",false,dialog,dialog::dispose));
        dialog.getRootPane().setDefaultButton(save);
        dialog.setVisible(true);
        return saved[0];
    }

    static String points(long value) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(value);
    }
}
