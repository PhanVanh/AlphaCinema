package view;

import java.awt.BorderLayout;
import java.util.Arrays;
import javax.swing.*;
import model.Row;
import service.CinemaService;
import static service.CinemaService.require;
import static view.Ui.*;

final class CustomerPage {
    private final MainFrame desk;

    CustomerPage(MainFrame desk) {
        this.desk=desk;
    }

    void show() throws Exception {
        Row account=desk.cinema.customerAccount(desk.user);
        JPanel body=panel(new BorderLayout(0,12),BG);
        JPanel information=form("Họ tên",label(account.s("name"),14,INK,false),
            "Tên đăng nhập",label(account.s("username"),14,INK,false),
            "Số điện thoại",label(account.s("phone"),14,INK,false),
            "Email",label(account.s("email"),14,INK,false));
        information.setBorder(pad(12));
        body.add(information,BorderLayout.NORTH);

        JPanel actions=row(BG);
        if (account.missing("loyalty_id")) {
            actions.add(button("Đăng ký khách hàng thân thiết",true,desk.frame,() -> {
                if (LoyaltyPage.registerSelf(desk,account)!=null) show();
            }));
        } else {
            actions.add(label("Điểm tích lũy: "+LoyaltyPage.points(account.l("points")),15,ACCENT,true));
        }
        actions.add(button("Đổi mật khẩu",false,desk.frame,desk::changeOwnPassword));
        JPanel accountBody=panel(new BorderLayout(),BG);
        accountBody.add(actions,BorderLayout.NORTH);
        body.add(accountBody,BorderLayout.CENTER);
        desk.page("Tài khoản",body,null);
    }

    static String register(JFrame owner,CinemaService cinema) {
        JTextField name=new JTextField(23);
        JTextField username=new JTextField(23);
        JTextField phone=new JTextField(23);
        JTextField email=new JTextField(23);
        JPasswordField password=new JPasswordField(23);
        JPasswordField repeat=new JPasswordField(23);
        JPanel content=panel(new BorderLayout(0,12),WHITE);
        content.add(form("Họ tên",name,"Tên đăng nhập",username,"Số điện thoại",phone,"Email",email,
            "Mật khẩu",password,"Nhập lại mật khẩu",repeat),BorderLayout.CENTER);
        JPanel actions=row(WHITE);
        content.add(actions,BorderLayout.SOUTH);
        JDialog dialog=dialog(owner,"Tạo tài khoản khách",content,530,375);
        String[] registered={null};
        JButton save=button("Đăng ký",true,dialog,() -> {
            char[] secret=password.getPassword();
            char[] confirmation=repeat.getPassword();
            try {
                require(Arrays.equals(secret,confirmation),"Hai mật khẩu không khớp.");
                cinema.registerCustomer(name.getText(),username.getText(),secret,text(phone,80),email.getText());
                registered[0]=username.getText().strip();
                dialog.dispose();
            } finally {
                Arrays.fill(secret,'\0');
                Arrays.fill(confirmation,'\0');
            }
        });
        actions.add(save);
        actions.add(button("Đóng",false,dialog,dialog::dispose));
        dialog.getRootPane().setDefaultButton(save);
        dialog.setVisible(true);
        return registered[0];
    }
}
