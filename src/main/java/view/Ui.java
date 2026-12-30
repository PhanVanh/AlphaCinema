package view;

import service.CinemaService;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;

final class Ui {
    static final Color BG = new Color(0xf1f4f8), WHITE = Color.WHITE, INK = new Color(0x172439),
        MUTED = new Color(0x53657a), NAV = new Color(0x122237), ACCENT = new Color(0x096856),
        LIGHT = new Color(0xe1f2eb), RED = new Color(0xa92738);
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");
    static final String[] RATINGS = {"P", "K", "T13", "T16", "T18"};
    private static final Locale VI = Locale.forLanguageTag("vi-VN");
    interface Action { void run() throws Exception; }

    static void theme() {
        for (Object key : new java.util.ArrayList<>(UIManager.getLookAndFeelDefaults().keySet())) {
            if (UIManager.get(key) instanceof Font) UIManager.put(key, new Font("Segoe UI", Font.PLAIN, 14));
        }
        UIManager.put("Table.selectionBackground", LIGHT);
        UIManager.put("Table.selectionForeground", INK);
        UIManager.put("Panel.background", WHITE);
        UIManager.put("OptionPane.background", WHITE);
        UIManager.put("Label.foreground", INK);
    }

    static JPanel panel(LayoutManager layout, Color bg) {
        JPanel p = new JPanel(layout);
        p.setBackground(bg);
        return p;
    }

    static JPanel column(Color bg) {
        JPanel p = panel(new FlowLayout(), bg);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    static JPanel row(Color bg) { return panel(new FlowLayout(FlowLayout.LEFT, 8, 5), bg); }
    static EmptyBorder pad(int n) { return new EmptyBorder(n,n,n,n); }

    static JLabel label(String text, int size, Color color, boolean bold) {
        JLabel l = new JLabel(text);
        l.setForeground(color);
        l.setFont(new Font("Segoe UI", bold ? Font.BOLD : Font.PLAIN, size));
        return l;
    }

    static JButton button(String label, boolean primary, Component owner, Action action) {
        JButton b = new JButton(label);
        b.setBackground(primary ? ACCENT : LIGHT);
        b.setForeground(primary ? WHITE : INK);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(9,15,9,15));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> run(owner, action));
        return b;
    }

    static void run(Component owner, Action action) {
        try { action.run(); }
        catch (Exception ex) { error(owner, ex); }
    }

    static void error(Component owner, Throwable ex) {
        String message = ex.getMessage();
        if (ex instanceof ClassNotFoundException) message = "Thiếu trình điều khiển SQL Server. Hãy chạy Run Project trong NetBeans để Maven tải thư viện JDBC.";
        JOptionPane.showMessageDialog(owner, message == null ? ex.toString() : message, "Không thể hoàn tất", JOptionPane.ERROR_MESSAGE);
    }

    static boolean confirm(Component owner, String label, Object form, String action) {
        int choice = JOptionPane.showOptionDialog(owner, form, label, JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE, null, new String[]{action, "Quay lại"}, action);
        return choice == 0;
    }

    static JDialog dialog(Window owner, String title, JPanel content, int width, int height) {
        JDialog d = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        content.setBorder(pad(16));
        d.setContentPane(content);
        d.setSize(width,height);
        d.setLocationRelativeTo(owner);
        return d;
    }

    static JScrollPane scroll(Component content) {
        JScrollPane s = new JScrollPane(content);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.getVerticalScrollBar().setUnitIncrement(20);
        return s;
    }

    static JPanel form(Object... fields) {
        JPanel p = panel(new GridBagLayout(), WHITE);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 3, 5, 8);
        c.anchor = GridBagConstraints.NORTHWEST;
        for (int i=0; i<fields.length; i+=2) {
            c.gridy = i / 2;
            c.gridx=0;
            c.weightx=0;
            c.fill=GridBagConstraints.NONE;
            p.add(label(fields[i].toString(),14,INK,true), c);
            c.gridx=1;
            c.weightx=1;
            c.fill=GridBagConstraints.HORIZONTAL;
            p.add((Component) fields[i+1], c);
        }
        return p;
    }

    static JTable table(String... headers) {
        JTable t = new JTable(new DefaultTableModel(headers,0) {
            @Override public boolean isCellEditable(int row,int col) { return false; }
        });
        t.setRowHeight(35);
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setFillsViewportHeight(true);
        t.getTableHeader().setReorderingAllowed(false);
        return t;
    }

    static void tableRow(JTable table, Object... row) { ((DefaultTableModel)table.getModel()).addRow(row); }
    static void clearTable(JTable t) { ((DefaultTableModel)t.getModel()).setRowCount(0); }

    static byte[] chooseImage(Component owner) throws Exception {
        JFileChooser f = new JFileChooser();
        f.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Ảnh PNG, JPG, GIF", "png", "jpg", "jpeg", "gif"));
        if (f.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return null;
        return readImage(f.getSelectedFile().toPath());
    }

    static byte[] readImage(java.nio.file.Path file) throws Exception {
        CinemaService.require(Files.size(file) <= 12_000_000, "Ảnh phải nhỏ hơn 12 MB.");
        byte[] bytes = Files.readAllBytes(file);
        CinemaService.require(ImageIO.read(new ByteArrayInputStream(bytes)) != null, "Tệp ảnh không hợp lệ.");
        return bytes;
    }

    static JLabel picture(byte[] bytes, int width, int height, String placeholder) {
        JLabel l = label(placeholder, 13, WHITE, true);
        l.setHorizontalAlignment(SwingConstants.CENTER);
        l.setOpaque(true);
        l.setBackground(NAV);
        l.setPreferredSize(new Dimension(width,height));
        if (bytes != null) {
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img != null) {
                    double scale = Math.min((double)width/img.getWidth(), (double)height/img.getHeight());
                    l.setText("");
                    l.setIcon(new ImageIcon(img.getScaledInstance((int)Math.max(1,img.getWidth()*scale),
                        (int)Math.max(1,img.getHeight()*scale), Image.SCALE_SMOOTH)));
                }
            } catch (java.io.IOException ignored) {}
        }
        return l;
    }

    static String money(long amount) { return String.format(VI, "%,d ₫", amount); }

    static String rating(String rating) {
        return switch (rating) {
            case "P" -> "P · Phù hợp mọi độ tuổi";
            case "K" -> "K · Dưới 13 tuổi cần người giám hộ đi cùng";
            case "T13" -> "T13 · Từ đủ 13 tuổi";
            case "T16" -> "T16 · Từ đủ 16 tuổi";
            default -> "T18 · Từ đủ 18 tuổi";
        };
    }

    static String text(JTextField f, int limit) {
        String value = f.getText().strip();
        CinemaService.require(value.length() <= limit, "Một mục vượt quá " + limit + " ký tự.");
        return value;
    }

    static String required(JTextField f, int limit, String name) {
        String value = text(f,limit);
        CinemaService.require(!value.isBlank(), "Nhập " + name + ".");
        return value;
    }

    static int selected(JTable t) {
        int index = t.getSelectedRow();
        CinemaService.require(index >= 0, "Chọn một dòng trước.");
        return t.convertRowIndexToModel(index);
    }
}

