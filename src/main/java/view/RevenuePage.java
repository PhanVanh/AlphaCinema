package view;

import dao.AdminDAO;
import dao.AdminDAO.Report;
import dao.AdminDAO.RevenueMode;
import dao.AdminDAO.RevenueScope;
import model.Row;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GridLayout;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import javax.swing.*;
import static service.CinemaService.require;
import static view.Ui.*;

final class RevenuePage {
    private final MainFrame desk;
    private final AdminDAO dao;
    private final JTable tickets=table("Phim","Số ghế đã bán","Tiền vé trước giảm");
    private final JTable services=table("Món / combo","Số lượng đã bán","Tiền dịch vụ trước giảm");
    private final JTable invoices=table("Hóa đơn","Tên phim","Thời điểm","Tiền vé","Dịch vụ",
        "Giảm giá","Điểm đã dùng","Thực thu","Ghi chú");
    private final JPanel metrics=panel(new GridLayout(1,5,8,0),BG);
    private final JLabel applied=label("",13,MUTED,false);
    private final JTabbedPane tabs=new JTabbedPane();
    private final JComboBox<Film> movies=new JComboBox<>();
    private final JTextField titleFilter=new JTextField(13);
    private final JTextField dateFilter=new JTextField(8);
    private final JTextField timeFilter=new JTextField(5);
    private final List<Row> displayed=new ArrayList<>();
    private RevenueScope active=RevenueScope.all();
    private String activeTitle="";
    private LocalDate anchor=LocalDate.now();

    RevenuePage(MainFrame desk, AdminDAO dao) {
        this.desk=desk;
        this.dao=dao;
    }

    void show() throws Exception {
        loadMovies();
        JPanel root=panel(new BorderLayout(0,14),BG);
        JPanel top=panel(new BorderLayout(0,8),BG);
        top.add(scopeControls(),BorderLayout.NORTH);
        top.add(metrics,BorderLayout.CENTER);
        top.add(applied,BorderLayout.SOUTH);
        root.add(top,BorderLayout.NORTH);
        tabs.addTab("Vé theo phim",scroll(tickets));
        tabs.addTab("Dịch vụ đã bán",scroll(services));
        tabs.addTab("Hóa đơn",invoicePanel());
        root.add(tabs,BorderLayout.CENTER);
        display(dao.report(desk.user,active));
        desk.page("Doanh thu",root,button("Làm mới",false,desk.frame,() -> {
            loadMovies();
            refreshReport();
        }));
    }

    private JPanel scopeControls() {
        ModeChoice[] choices={
            new ModeChoice(RevenueMode.ALL,"Tất cả"),
            new ModeChoice(RevenueMode.MOVIE,"Theo phim đang chiếu"),
            new ModeChoice(RevenueMode.DAY,"Theo ngày"),
            new ModeChoice(RevenueMode.WEEK,"Theo tuần"),
            new ModeChoice(RevenueMode.MONTH,"Theo tháng")
        };
        JComboBox<ModeChoice> mode=new JComboBox<>(choices);
        mode.setName("revenueMode");
        CardLayout layout=new CardLayout();
        JPanel options=panel(layout,BG);
        options.add(panel(new BorderLayout(),BG),RevenueMode.ALL.name());
        movies.setName("revenueMovie");
        movies.setPrototypeDisplayValue(new Film(-1,"Phim đang chiếu trong danh sách"));
        JPanel pickFilm=row(BG);
        pickFilm.add(movies);
        options.add(pickFilm,RevenueMode.MOVIE.name());

        JButton day=button(anchor.format(DATE),false,desk.frame,() -> {});
        day.setName("revenueDate");
        day.addActionListener(e -> {
            ModeChoice selected=(ModeChoice)mode.getSelectedItem();
            String title=selected.mode()==RevenueMode.WEEK ? "Chọn ngày thuộc tuần" : "Chọn ngày doanh thu";
            var selectedDays=new LinkedHashSet<>(List.of(anchor));
            CalendarPanel calendar=new CalendarPanel(YearMonth.from(anchor),selectedDays,false,
                date -> date.getYear()>=1 && date.getYear()<=9999,month -> {},() -> {});
            if (confirm(desk.frame,title,calendar,"Chọn ngày")) {
                anchor=selectedDays.iterator().next();
                day.setText(anchor.format(DATE));
            }
        });
        JPanel pickDay=row(BG);
        JLabel dateLabel=label("Ngày",13,INK,true);
        pickDay.add(dateLabel);
        pickDay.add(day);
        options.add(pickDay,"DATE");

        JComboBox<Integer> month=new JComboBox<>();
        month.setName("revenueMonth");
        for (int value=1;value<=12;value++) month.addItem(value);
        month.setSelectedItem(anchor.getMonthValue());
        JSpinner year=new JSpinner(new SpinnerNumberModel(anchor.getYear(),1,9999,1));
        year.setName("revenueYear");
        year.setEditor(new JSpinner.NumberEditor(year,"0000"));
        JPanel pickMonth=row(BG);
        pickMonth.add(label("Tháng",13,INK,true));
        pickMonth.add(month);
        pickMonth.add(label("Năm",13,INK,true));
        pickMonth.add(year);
        options.add(pickMonth,RevenueMode.MONTH.name());

        mode.addActionListener(e -> {
            RevenueMode kind=((ModeChoice)mode.getSelectedItem()).mode();
            if (kind==RevenueMode.DAY || kind==RevenueMode.WEEK) {
                dateLabel.setText(kind==RevenueMode.DAY ? "Ngày" : "Ngày thuộc tuần");
                layout.show(options,"DATE");
            } else {
                layout.show(options,kind.name());
            }
        });

        JPanel controls=row(BG);
        controls.add(label("Xem doanh thu",14,INK,true));
        controls.add(mode);
        controls.add(options);
        controls.add(button("Xem",true,desk.frame,() -> {
            RevenueMode kind=((ModeChoice)mode.getSelectedItem()).mode();
            Film movie=(Film)movies.getSelectedItem();
            LocalDate when=null;
            Integer movieId=null;
            String title="";
            switch (kind) {
                case MOVIE -> {
                    require(movie!=null,"Chọn phim đang chiếu để xem doanh thu.");
                    movieId=movie.id();
                    title=movie.title();
                }
                case DAY, WEEK -> when=anchor;
                case MONTH -> {
                    year.commitEdit();
                    when=LocalDate.of((int)year.getValue(),(int)month.getSelectedItem(),1);
                }
                default -> {}
            }
            RevenueScope selected=new RevenueScope(kind,movieId,when);
            Report report=dao.report(desk.user,selected);
            active=selected;
            activeTitle=title;
            clearInvoiceFilters();
            display(report);
        }));
        return controls;
    }

    private void loadMovies() throws Exception {
        Film previous=(Film)movies.getSelectedItem();
        Film[] available=dao.revenueMovies(desk.user).stream()
            .map(row -> new Film(row.i("id"),row.s("title"))).toArray(Film[]::new);
        movies.setModel(new DefaultComboBoxModel<>(available));
        if (previous!=null) {
            for (Film film:available) {
                if (film.id()==previous.id()) movies.setSelectedItem(film);
            }
        }
        movies.setEnabled(available.length!=0);
        movies.setToolTipText(available.length==0 ? "Chưa có phim đang chiếu." : null);
    }

    private void display(Report report) {
        clearTable(tickets);
        clearTable(services);
        for (Row item:report.tickets()) tableRow(tickets,item.s("title"),item.l("units"),money(item.l("revenue")));
        for (Row item:report.services()) tableRow(services,item.s("name"),item.l("units"),money(item.l("revenue")));
        Row total=report.totals();
        metrics.removeAll();
        metric("Tiền vé",money(total.l("tickets")));
        metric("Tiền dịch vụ",money(total.l("food")));
        metric("Giảm giá",money(total.l("discounts")));
        metric("Trừ điểm",money(total.l("points_spent")));
        metric("Thực thu",money(total.l("net")));
        metrics.revalidate();
        metrics.repaint();
        tabs.setTitleAt(2,"Hóa đơn ("+total.l("orders")+")");
        showInvoices(report.invoices());
        applied.setText(switch (active.mode()) {
            case ALL -> "Tất cả thời điểm thanh toán";
            case MOVIE -> "Phim đang chiếu · "+activeTitle;
            case DAY -> "Ngày thanh toán · "+total.date("period_start").format(DATE);
            case WEEK, MONTH -> (active.mode()==RevenueMode.WEEK ? "Tuần thanh toán · " : "Tháng thanh toán · ")
                +total.date("period_start").format(DATE)+" – "+total.date("period_end").format(DATE);
        });
    }

    private void refreshReport() throws Exception {
        display(dao.report(desk.user,active));
        if (!titleFilter.getText().isBlank() || !dateFilter.getText().isBlank() || !timeFilter.getText().isBlank()) {
            searchInvoices();
        }
    }

    private JPanel invoicePanel() {
        invoices.getColumnModel().getColumn(1).setPreferredWidth(240);
        invoices.getColumnModel().getColumn(2).setPreferredWidth(132);
        dateFilter.setToolTipText("dd/MM/yyyy");
        timeFilter.setToolTipText("HH hoặc HH:mm");
        JPanel filters=row(WHITE);
        filters.add(label("Tên phim",13,INK,true));
        filters.add(titleFilter);
        filters.add(label("Ngày",13,INK,true));
        filters.add(dateFilter);
        filters.add(label("Giờ",13,INK,true));
        filters.add(timeFilter);
        JButton find=button("Tìm",true,desk.frame,this::searchInvoices);
        filters.add(find);
        filters.add(button("Xóa lọc",false,desk.frame,() -> {
            clearInvoiceFilters();
            searchInvoices();
        }));
        for (JTextField field:List.of(titleFilter,dateFilter,timeFilter)) field.addActionListener(e -> find.doClick());

        JPanel body=panel(new BorderLayout(0,6),WHITE);
        body.add(filters,BorderLayout.NORTH);
        body.add(scroll(invoices),BorderLayout.CENTER);
        JPanel footer=row(WHITE);
        JButton cancel=button("Hủy hóa đơn",false,desk.frame,() -> {
            Row invoice=displayed.get(selected(invoices));
            String message="Hủy hóa đơn #"+invoice.i("id")+" của phim "+invoice.s("title")
                +"? Các ghế thuộc hóa đơn sẽ trở về trạng thái trống.";
            if (!confirm(desk.frame,"Xác nhận hủy hóa đơn",message,"Hủy hóa đơn")) return;
            desk.cinema.cancelInvoice(desk.user,invoice.i("id"));
            refreshReport();
        });
        cancel.setForeground(RED);
        Runnable updateCancel=() -> {
            int selected=invoices.getSelectedRow();
            cancel.setEnabled(selected>=0 && selected<displayed.size() && displayed.get(selected).missing("cancelled_at"));
        };
        invoices.getSelectionModel().addListSelectionListener(e -> updateCancel.run());
        invoices.getModel().addTableModelListener(e -> SwingUtilities.invokeLater(updateCancel));
        updateCancel.run();
        footer.add(cancel);
        footer.add(button("Lịch sử hủy hóa đơn",false,desk.frame,() ->
            AuditHistory.orders(desk.frame,dao.orderCancelHistory(desk.user,active))));
        body.add(footer,BorderLayout.SOUTH);
        return body;
    }

    private void clearInvoiceFilters() {
        titleFilter.setText("");
        dateFilter.setText("");
        timeFilter.setText("");
    }

    private void searchInvoices() throws Exception {
        LocalDate day=null;
        if (!dateFilter.getText().isBlank()) {
            try {
                day=LocalDate.parse(dateFilter.getText().strip(),DATE.withResolverStyle(java.time.format.ResolverStyle.STRICT));
                require(day.getYear()>=1 && day.getYear()<=9999,"Ngày phải trong phạm vi năm 0001 đến 9999.");
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("Nhập ngày theo dạng dd/MM/yyyy, ví dụ 21/12/2026.");
            }
        }
        String value=timeFilter.getText().strip();
        int hour=-1,minute=-1;
        if (!value.isEmpty()) {
            require(value.matches("(?:[01]?[0-9]|2[0-3])(?::[0-5][0-9])?"),
                "Nhập giờ theo dạng HH hoặc HH:mm, ví dụ 13 hoặc 13:19.");
            String[] parts=value.split(":");
            hour=Integer.parseInt(parts[0]);
            if (parts.length==2) minute=Integer.parseInt(parts[1]);
        }
        showInvoices(dao.findInvoices(desk.user,text(titleFilter,200),day,hour,minute,active));
    }

    private void showInvoices(List<Row> rows) {
        displayed.clear();
        displayed.addAll(rows);
        clearTable(invoices);
        for (Row invoice:displayed) {
            tableRow(invoices,"#"+invoice.i("id"),invoice.s("title"),invoice.time("paid_at").format(STAMP),
                money(invoice.l("ticket_total")),money(invoice.l("food_total")),money(invoice.l("discount_amount")),
                money(invoice.l("points_spent")),money(invoice.l("total")),invoice.missing("cancelled_at") ? "" : "Đã hủy");
        }
    }

    private void metric(String key,String value) {
        JPanel box=column(WHITE);
        box.setBorder(pad(12));
        box.add(label(key,13,MUTED,false));
        box.add(Box.createVerticalStrut(5));
        box.add(label(value,19,INK,true));
        metrics.add(box);
    }

    private record Film(int id,String title) {
        @Override public String toString() { return title; }
    }

    private record ModeChoice(RevenueMode mode,String label) {
        @Override public String toString() { return label; }
    }
}

