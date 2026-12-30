package view;

import config.DBConnection;
import dao.Jdbc;
import model.User;
import service.CinemaService;
import util.RememberedLogin;
import java.awt.*;
import java.util.*;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import static view.Ui.*;

public final class LoginFrame {
    private final JFrame frame = new JFrame("Alpha Cinema - Rạp chiếu phim của mọi nhà");
    private CinemaService cinema;
    private dao.AdminDAO adminDao;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Ui.theme();
            new LoginFrame().start();
        });
    }

    private void start() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(960,640));
        frame.setSize(1180,760);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        connectOnStart(DBConnection.startupConfig());
    }
    private void connectOnStart(DBConnection.Config config) {
        Jdbc db = new Jdbc(new DBConnection(config));
        JPanel loading = panel(new BorderLayout(), BG);
        JLabel status = label("Đang kết nối SQL Server…", 18, INK, true);
        status.setHorizontalAlignment(SwingConstants.CENTER);
        loading.add(status, BorderLayout.CENTER);
        frame.setContentPane(loading);
        frame.revalidate();
        new SwingWorker<CinemaService, Void>() {
            @Override protected CinemaService doInBackground() throws Exception {
                db.initialize();
                CinemaService service = new CinemaService(db);
                service.ensureDefaultAdmin();
                return service;
            }

            @Override protected void done() {
                try {
                    cinema = get();
                    adminDao = new dao.AdminDAO(db);
                    login();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    login();
                } catch (ExecutionException ex) {
                    login();
                    error(frame, ex.getCause());
                }
            }
        }.execute();
    }

    private void login() {
        JPanel root = panel(new GridLayout(1,2),BG);
        JPanel brand = panel(new GridBagLayout(),NAV);
        JPanel words = column(NAV);
        words.add(label("Alpha Cinema",54,WHITE,true));
        words.add(Box.createVerticalStrut(12));
        words.add(label("Rạp chiếu phim của mọi nhà",23,new Color(0x9de5cd),false));
        brand.add(words);
        root.add(brand);
        JPanel right = panel(new GridBagLayout(),BG);
        JPanel card = column(WHITE);
        card.setBorder(pad(30));
        JLabel title = label("Đăng nhập",32,INK,true);
        card.add(title);
        card.add(Box.createVerticalStrut(15));
        JTextField username = new JTextField(19);
        JPasswordField password = new JPasswordField(19);
        JCheckBox remember = new JCheckBox("Nhớ tài khoản");
        remember.setOpaque(false);
        JLabel rememberStatus = label("",12,RED,false);
        try {
            RememberedLogin.Entry saved = RememberedLogin.load();
            if (saved != null) {
                username.setText(saved.username());
                try { password.setText(new String(saved.password())); }
                finally { Arrays.fill(saved.password(),'\0'); }
                remember.setSelected(true);
            }
        } catch (Exception ex) {
            rememberStatus.setText("Không khôi phục được tài khoản đã lưu.");
        }
        remember.addActionListener(e -> {
            if (!remember.isSelected()) {
                try { RememberedLogin.clear(); rememberStatus.setText(""); }
                catch (java.io.IOException ex) { rememberStatus.setText("Không xóa được tài khoản đã lưu."); }
            }
        });
        JPanel credentials = form("Tên đăng nhập",username,"Mật khẩu",password);
        credentials.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(credentials);
        card.add(Box.createVerticalStrut(6));
        card.add(remember);
        card.add(rememberStatus);
        card.add(Box.createVerticalStrut(12));
        JButton signIn = button("Đăng nhập",true,frame,() -> {
            char[] secret = password.getPassword();
            try {
                User user = cinema.login(username.getText().strip(),secret);
                if (remember.isSelected()) {
                    try { RememberedLogin.save(user.username(),secret); }
                    catch (java.io.IOException ex) {
                        JOptionPane.showMessageDialog(frame,"Đã đăng nhập. Không lưu được tài khoản trên máy này.");
                    }
                }
                new MainFrame(frame,cinema,user,adminDao,this::login).open();
            } finally { Arrays.fill(secret,'\0'); password.setText(""); }
        });
        card.add(signIn);
        card.add(Box.createVerticalStrut(8));
        signIn.setEnabled(cinema != null);
        if (cinema != null) {
            card.add(button("Đăng ký",true,frame,() -> {
                String registered=CustomerPage.register(frame,cinema);
                if (registered!=null) {
                    username.setText(registered);
                    password.setText("");
                    password.requestFocusInWindow();
                }
            }));
        }
        if (cinema == null) {
            card.add(Box.createVerticalStrut(8));
            card.add(label("Chưa kết nối được SQL Server",13,RED,false));
            card.add(button("Thử kết nối lại",false,frame,() -> {
                frame.getRootPane().setDefaultButton(null);
                connectOnStart(DBConnection.startupConfig());
            }));
        }
        right.add(card);
        root.add(right);
        frame.setContentPane(root);
        frame.getRootPane().setDefaultButton(signIn);
        frame.revalidate();
        frame.repaint();
    }
}
