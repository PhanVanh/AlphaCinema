package view;

import model.*;
import service.CinemaService;
import java.awt.*;
import java.time.LocalDate;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import static view.Ui.*;
import static service.CinemaService.*;

final class BookingDialog {
    private final MainFrame desk;
    private final CinemaService cinema;
    private final Row movie;

    BookingDialog(MainFrame desk, Row movie) {
        this.desk=desk;
        this.cinema=desk.cinema;
        this.movie=movie;
    }

    void shows() throws Exception {
        JPanel root = panel(new BorderLayout(0,12),WHITE);
        JPanel header = column(WHITE);
        header.add(label(movie.s("title"),25,INK,true));
        header.add(label(rating(movie.s("rating")),14,RED,true));
        JPanel dates = row(WHITE);
        dates.add(label("Ngày chiếu",14,INK,true));
        JComboBox<LocalDate> day = new JComboBox<>();
        day.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus) {
                return super.getListCellRendererComponent(list,value instanceof LocalDate d ? d.format(DATE) : "",
                    index,selected,focus);
            }
        });
        dates.add(day);
        dates.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.add(dates);
        root.add(header,BorderLayout.NORTH);
        JTable listings = table("Giờ chiếu","Phòng","Ghế trống","Trạng thái");
        root.add(scroll(listings),BorderLayout.CENTER);
        JPanel actions = row(WHITE);
        root.add(actions,BorderLayout.SOUTH);
        JDialog d = dialog(desk.frame,"Chọn suất chiếu",root,710,470);
        List<BookingShow> all = new ArrayList<>(), visible = new ArrayList<>();
        Consumer<List<BookingShow>> display = shows -> {
            if (all.equals(shows)) return;
            int selectedRow = listings.getSelectedRow();
            Integer selectedId = selectedRow >= 0 && selectedRow < visible.size()
                ? visible.get(selectedRow).id() : null;
            LocalDate previous = (LocalDate)day.getSelectedItem();
            all.clear();
            all.addAll(shows);
            List<LocalDate> days = shows.stream().map(BookingShow::day).distinct().toList();
            day.setModel(new DefaultComboBoxModel<>(days.toArray(LocalDate[]::new)));
            if (previous != null && days.contains(previous)) day.setSelectedItem(previous);
            render(day,all,visible,listings);
            for (int i=0; i<visible.size(); i++) {
                if (Objects.equals(selectedId,visible.get(i).id())) listings.setRowSelectionInterval(i,i);
            }
        };
        int[] generation = {0};
        Ui.Action refresh = () -> {
            generation[0]++;
            display.accept(cinema.bookingShows(movie.i("id")));
        };
        JButton next = button("Xác nhận suất",true,d,() -> {
            seats(d,visible.get(selected(listings)));
            if (d.isDisplayable()) refresh.run();
        });
        JButton cancel = button("Hủy vé",false,d,() -> {
            seats(d,visible.get(selected(listings)),true);
            refresh.run();
        });
        Runnable update = () -> {
            int index = listings.getSelectedRow();
            BookingShow show = index >= 0 && index < visible.size() ? visible.get(index) : null;
            next.setEnabled(show != null && show.canBook());
            cancel.setEnabled(show != null && show.hasSales());
        };
        actions.add(next);
        actions.add(button("Làm mới",false,d,refresh));
        if (desk.user.admin()) {
            actions.add(button("Khóa / Mở khóa suất",false,d,() -> {
                cinema.toggleLock(desk.user,visible.get(selected(listings)).id());
                refresh.run();
            }));
            actions.add(cancel);
        }
        listings.getSelectionModel().addListSelectionListener(e -> update.run());
        day.addActionListener(e -> {
            render(day,all,visible,listings);
            update.run();
        });
        refresh.run();
        update.run();
        boolean[] refreshing = {false};
        javax.swing.Timer timer = new javax.swing.Timer(2000,e -> {
            if (refreshing[0] || !d.isActive()) return;
            int version = generation[0];
            refreshing[0] = true;
            new SwingWorker<List<BookingShow>,Void>() {
                @Override protected List<BookingShow> doInBackground() throws Exception {
                    return cinema.bookingShows(movie.i("id"));
                }
                @Override protected void done() {
                    refreshing[0] = false;
                    if (!d.isDisplayable() || version != generation[0]) return;
                    try {
                        display.accept(get());
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException ex) {
                        // Keep showing the last result and retry on the next refresh.
                    }
                }
            }.execute();
        });
        timer.start();
        try { d.setVisible(true); } finally { timer.stop(); }
    }

    private static String status(String code) {
        return switch (code) {
            case "LOCKED" -> "Đã khóa";
            case "AUTO_LOCKED" -> "Đã khóa tự động";
            case "UNAVAILABLE" -> "Chưa mở bán";
            case "SOLD_OUT" -> "Hết ghế";
            default -> "Mở bán";
        };
    }

    private void render(JComboBox<LocalDate> day,List<BookingShow> all,List<BookingShow> visible,JTable table) {
        visible.clear();
        clearTable(table);
        LocalDate date = (LocalDate)day.getSelectedItem();
        for (BookingShow show : all) {
            if (!show.day().equals(date)) continue;
            visible.add(show);
            String hour = show.start().format(TIME);
            if (show.locked()) hour = "<html><strike>" + hour + "</strike></html>";
            tableRow(table,hour,"Phòng "+show.room(),show.freeSeats(),status(show.status()));
        }
    }

    private void seats(JDialog owner, BookingShow show) throws Exception {
        seats(owner,show,false);
    }

    private void seats(JDialog owner, BookingShow show, boolean cancelling) throws Exception {
        Map<String,Integer> booked = cancelling ? cinema.soldSeatOrders(show.id()) : Map.of();
        if (cancelling) require(!booked.isEmpty(),"Suất chiếu chưa có ghế đã đặt.");
        Set<String> sold = cancelling ? booked.keySet() : cinema.soldSeats(show.id());
        Set<String> picked=new LinkedHashSet<>();
        Map<Character,List<Row>> seatRows = new LinkedHashMap<>();
        Map<String,Integer> prices = new LinkedHashMap<>();
        for (Row seat : cinema.seatLayout(show.id())) {
            seatRows.computeIfAbsent(seat.s("code").charAt(0),key -> new ArrayList<>()).add(seat);
            prices.putIfAbsent(seat.s("kind"),seat.i("price"));
        }
        JPanel root=panel(new BorderLayout(0,14),WHITE);
        JPanel head=column(WHITE);
        head.add(label(movie.s("title"),25,INK,true));
        head.add(label(rating(movie.s("rating")),14,RED,true));
        head.add(label(show.start().format(STAMP) + "  ·  Phòng " + show.room(),14,MUTED,false));
        root.add(head,BorderLayout.NORTH);
        JPanel plan=column(WHITE);
        JLabel screen=label("MÀN HÌNH",14,WHITE,true);
        screen.setHorizontalAlignment(SwingConstants.CENTER);
        screen.setOpaque(true);
        screen.setBackground(NAV);
        screen.setAlignmentX(Component.CENTER_ALIGNMENT);
        screen.setMaximumSize(new Dimension(470,32));
        plan.add(screen);
        plan.add(Box.createVerticalStrut(10));
        JLabel summary=label("",15,INK,true);
        JDialog d=dialog(owner,cancelling ? "Chọn ghế để hủy vé" : "Chọn ghế",root,815,660);
        JButton next=button(cancelling ? "Hủy vé đã chọn" : "Tiếp tục",true,d,() -> {
            if (cancelling) {
                cancelPickedSeats(d,show,booked,picked);
                return;
            }
            if (checkout(d,show,new LinkedHashSet<>(picked))) {
                d.dispose();
                owner.dispose();
            }
        });
        Ui.Action count=() -> {
            if (cancelling) {
                Row selection = cinema.cancelSelection(desk.user,show.id(),picked);
                summary.setText("Đã chọn " + selection.i("selected_seats") + " ghế thuộc "
                    + selection.i("selected_invoices") + " hóa đơn");
                next.setEnabled(selection.i("selected_seats")>0);
                return;
            }
            Row quote = cinema.seatPreview(show.id(),picked);
            summary.setText("Thường "+quote.i("standard_count")+"   ·   VIP "+quote.i("vip_count")
                +"   ·   Đôi "+quote.i("pair_count")+"   ·   Tổng "+money(quote.l("total")));
            next.setEnabled(!picked.isEmpty());
        };
        for (List<Row> seats : seatRows.values()) {
            JPanel line=panel(new FlowLayout(FlowLayout.CENTER,6,3),WHITE);
            for (Row seat : seats) {
                String code = seat.s("code");
                String kind = seat.s("kind");
                Color idle = switch (kind) {
                    case "PAIR" -> new Color(0xf0dbed);
                    case "VIP" -> new Color(0xffe7b4);
                    default -> new Color(0xdceafa);
                };
                JToggleButton toggle=new JToggleButton(code);
                toggle.setFocusPainted(false);
                toggle.setMargin(new Insets(2, 4, 2, 4));
                toggle.setHorizontalAlignment(SwingConstants.CENTER);
                Dimension seatSize = toggle.getPreferredSize();
                toggle.setPreferredSize(new Dimension(
                    Math.max(kind.equals("PAIR") ? 91 : 49, seatSize.width), Math.max(33, seatSize.height)));
                boolean selectable = cancelling == sold.contains(code);
                toggle.setEnabled(selectable);
                toggle.setOpaque(true);
                toggle.setBackground(selectable ? idle : new Color(0xd0d4da));
                toggle.setToolTipText(code + " · " + (cancelling
                    ? (selectable ? "Hóa đơn #" + booked.get(code) : "Ghế trống")
                    : (selectable ? money(seat.i("price")) : "Đã bán")));
                toggle.addActionListener(e -> {
                    if (toggle.isSelected()) picked.add(code); else picked.remove(code);
                    toggle.setForeground(toggle.isSelected()?WHITE:INK);
                    toggle.setBackground(toggle.isSelected()?ACCENT:idle);
                    next.setEnabled(false);
                    Ui.run(d,count);
                });
                line.add(toggle);
            }
            plan.add(line);
        }
        JPanel legend=panel(new FlowLayout(FlowLayout.CENTER,14,5),WHITE);
        if (cancelling) {
            legend.add(label("Chọn ghế đã đặt · Màu xám là ghế trống",13,MUTED,false));
        } else {
            legend.add(label("Thường "+money(prices.get("STANDARD")),13,INK,false));
            legend.add(label("VIP "+money(prices.get("VIP")),13,INK,false));
            legend.add(label("Đôi "+money(prices.get("PAIR")),13,INK,false));
            legend.add(label("Xám · Đã bán",13,MUTED,false));
        }
        plan.add(legend);
        root.add(scroll(plan),BorderLayout.CENTER);
        JPanel footer=panel(new BorderLayout(10,0),WHITE);
        footer.add(summary,BorderLayout.CENTER);
        footer.add(next,BorderLayout.EAST);
        root.add(footer,BorderLayout.SOUTH);
        count.run();
        d.setVisible(true);
    }

    private void cancelPickedSeats(JDialog dialog, BookingShow show, Map<String,Integer> booked, Set<String> picked)
            throws Exception {
        Map<String,Integer> selected = new TreeMap<>();
        for (String seat : picked) selected.put(seat,booked.get(seat));
        Row selection = cinema.cancelSelection(desk.user,show.id(),picked);
        require(selection.i("selected_seats")==picked.size(),"Ghế đã thay đổi. Hãy mở lại sơ đồ phòng.");
        String orders = selection.s("invoices");
        String seats = selection.s("released_seats");
        JTextArea warning = new JTextArea("Hủy toàn bộ hóa đơn " + orders
            + ". Các ghế sau sẽ được trả về trạng thái trống.\n" + seats,4,35);
        warning.setLineWrap(true);
        warning.setWrapStyleWord(true);
        warning.setEditable(false);
        if (confirm(dialog,"Xác nhận hủy vé",scroll(warning),"Hủy hóa đơn")) {
            cinema.cancelTickets(desk.user,show.id(),selected);
            dialog.dispose();
        }
    }
    private boolean checkout(JDialog owner,BookingShow show,Set<String> seats) throws Exception {
        Quote initial=cinema.quote(desk.user,show.id(),seats,Map.of(),"",null);
        JPanel root=panel(new BorderLayout(0,12),WHITE);
        JPanel header=column(WHITE);
        header.add(label("Thanh toán",27,INK,true));
        header.add(label(movie.s("title")+"  ·  "+show.start().format(STAMP)+"  ·  Phòng "+show.room(),15,MUTED,false));
        header.add(label("Ghế "+String.join(", ",new TreeSet<>(seats))+"  ·  "+money(initial.ticketTotal()),14,INK,false));
        root.add(header,BorderLayout.NORTH);
        JPanel shop=column(WHITE);
        shop.add(label("Combo đi kèm",17,INK,true));
        Map<Integer,JSpinner> boxes=new LinkedHashMap<>();
        for (Row p : cinema.products()) {
            if (p.i("stock")==0) continue;
            JSpinner quantity=new JSpinner(new SpinnerNumberModel(0,0,p.i("stock"),1));
            quantity.setPreferredSize(new Dimension(80,28));
            quantity.setToolTipText("Còn "+p.i("stock"));
            boxes.put(p.i("id"),quantity);
            JPanel line=panel(new BorderLayout(10,4),BG);
            line.setBorder(pad(8));
            line.setMaximumSize(new Dimension(Integer.MAX_VALUE,65));
            line.setAlignmentX(Component.LEFT_ALIGNMENT);
            line.add(label(p.s("name")+"  ·  "+money(p.i("price")),14,INK,true),BorderLayout.NORTH);
            JLabel description=label(p.s("description"),13,MUTED,false);
            description.setToolTipText(p.s("description"));
            line.add(description,BorderLayout.CENTER);
            line.add(quantity,BorderLayout.EAST);
            shop.add(line);
            shop.add(Box.createVerticalStrut(4));
        }
        if (boxes.isEmpty()) shop.add(label("Chưa có món đang bán.",14,MUTED,false));
        root.add(scroll(shop),BorderLayout.CENTER);
        JPanel bottom=column(WHITE);
        JPanel controls=row(WHITE);
        JTextField code=new JTextField(12);
        controls.add(label("Mã giảm giá",14,INK,true));
        controls.add(code);
        controls.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel total=label("Tổng phải trả  "+money(initial.total()),19,ACCENT,true);
        JLabel adjustments=label(" ",13,MUTED,false);
        root.add(bottom,BorderLayout.SOUTH);
        JDialog d=dialog(owner,"Thanh toán",root,790,665);
        LoyaltyCheckout loyalty=desk.user.customer() ? null : new LoyaltyCheckout(d,total,adjustments);
        CustomerPoints ownPoints=desk.user.customer()
            ? new CustomerPoints(cinema.customerAccount(desk.user),total,adjustments) : null;
        if (loyalty != null) bottom.add(loyalty.form);
        if (ownPoints != null) bottom.add(ownPoints.form);
        bottom.add(controls);
        bottom.add(total);
        bottom.add(adjustments);
        boolean[] completed={false};
        JButton recalculate=button("Tính tổng",false,d,() -> {
            Quote q=cinema.quote(desk.user,show.id(),seats,quantities(boxes),text(code,40),
                loyalty == null ? ownPoints.selection() : loyalty.selection());
            displayTotal(q,total,adjustments);
            if (loyalty != null && q.loyalty()!=null) loyalty.showBalance(q.pointsAvailable());
            if (ownPoints != null) ownPoints.showBalance(q.pointsAvailable());
        });
        controls.add(recalculate);
        if (ownPoints != null) ownPoints.amount.addActionListener(e -> recalculate.doClick());
        controls.add(button("Thanh toán",true,d,() -> {
            Map<Integer,Integer> food=quantities(boxes);
            Quote q=cinema.quote(desk.user,show.id(),seats,food,text(code,40),
                loyalty == null ? ownPoints.selection() : loyalty.selection());
            displayTotal(q,total,adjustments);
            if (loyalty != null && q.loyalty()!=null) loyalty.showBalance(q.pointsAvailable());
            if (ownPoints != null) ownPoints.showBalance(q.pointsAvailable());
            byte[] qr=cinema.paymentQr(q.total());
            if (invoice(d,show,seats,food,q,qr)) {
                completed[0]=true;
                d.dispose();
            }
        }));
        if (loyalty != null) {
            controls.add(button("Thêm khách hàng thân thiết",false,d,() -> {
                Row customer=LoyaltyPage.createCustomer(desk,d,text(loyalty.phone,80));
                if (customer != null) {
                    loyalty.phone.setText(customer.s("phone"));
                    loyalty.showCustomer(customer);
                }
            }));
            loyalty.earn.addActionListener(e -> recalculate.doClick());
            loyalty.pointsToSpend.addActionListener(e -> recalculate.doClick());
        }
        d.setVisible(true);
        return completed[0];
    }

    private static void displayTotal(Quote quote,JLabel total,JLabel adjustments) {
        total.setText("Tổng phải trả  "+money(quote.total()));
        List<String> details=new ArrayList<>();
        if (quote.discount()>0) details.add("Mã giảm giá −"+money(quote.discount()));
        if (quote.pointsSpent()>0) details.add("Dùng "+LoyaltyPage.points(quote.pointsSpent())+" điểm");
        if (quote.pointsEarned()>0) details.add("Tích "+LoyaltyPage.points(quote.pointsEarned())+" điểm");
        adjustments.setText(details.isEmpty() ? " " : String.join("   ·   ",details));
    }

    private static final class CustomerPoints {
        private final JPanel form=column(WHITE);
        private final JPanel amountRow=row(WHITE);
        private final JCheckBox use=new JCheckBox("Sử dụng điểm");
        private final JTextField amount=new JTextField(12);
        private final JLabel balance=label("",13,INK,true);
        private final boolean member;

        CustomerPoints(Row account,JLabel total,JLabel adjustments) {
            member=!account.missing("loyalty_id");
            JPanel options=row(WHITE);
            options.setAlignmentX(Component.LEFT_ALIGNMENT);
            options.add(balance);
            form.setAlignmentX(Component.LEFT_ALIGNMENT);
            form.add(options);
            if (!member) {
                balance.setText("Điểm tích lũy: bạn có thể đăng ký làm khách hàng thân thiết tại phần tài khoản");
                return;
            }
            options.add(use);
            JLabel amountLabel=label("Số điểm muốn dùng",14,INK,true);
            amountLabel.setLabelFor(amount);
            Runnable markTotalOutdated=() -> {
                total.setText("Tổng phải trả  ·  Bấm Tính tổng để cập nhật");
                adjustments.setText(" ");
            };
            amount.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { markTotalOutdated.run(); }
                @Override public void removeUpdate(DocumentEvent e) { markTotalOutdated.run(); }
                @Override public void changedUpdate(DocumentEvent e) { markTotalOutdated.run(); }
            });
            amountRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            amountRow.add(amountLabel);
            amountRow.add(amount);
            amountRow.setVisible(false);
            form.add(amountRow);
            use.addActionListener(e -> {
                amountRow.setVisible(use.isSelected());
                if (use.isSelected()) SwingUtilities.invokeLater(amount::requestFocusInWindow);
                total.setText("Tổng phải trả  ·  Bấm Tính tổng để cập nhật");
                adjustments.setText(" ");
            });
            showBalance(account.l("points"));
        }

        Quote.Loyalty selection() {
            return use.isSelected() ? new Quote.Loyalty(null,Quote.LoyaltyMode.SPEND,text(amount,32)) : null;
        }

        void showBalance(long points) {
            if (!member) return;
            balance.setText("Điểm tích lũy: "+LoyaltyPage.points(points)+" điểm");
            use.setEnabled(points>0 || use.isSelected());
        }
    }

    private final class LoyaltyCheckout {
        private final JPanel form=column(WHITE);
        private final JTextField phone=new JTextField(14);
        private final JLabel status=label(" ",13,MUTED,false);
        private final JRadioButton earn=new JRadioButton("Tích điểm");
        private final JRadioButton spend=new JRadioButton("Sử dụng điểm");
        private final ButtonGroup modes=new ButtonGroup();
        private final JPanel redemption=row(WHITE);
        private final JTextField pointsToSpend=new JTextField(12);
        private final JLabel total;
        private final JLabel adjustments;
        private Row customer;

        LoyaltyCheckout(JDialog dialog,JLabel total,JLabel adjustments) {
            this.total=total;
            this.adjustments=adjustments;
            form.setAlignmentX(Component.LEFT_ALIGNMENT);
            JPanel lookup=row(WHITE);
            lookup.setAlignmentX(Component.LEFT_ALIGNMENT);
            lookup.add(label("Số điện thoại khách hàng",14,INK,true));
            lookup.add(phone);
            JButton find=button("Xác nhận số",false,dialog,() -> {
                showCustomer(null);
                showCustomer(cinema.loyaltyCustomer(desk.user,text(phone,80)).orElse(null));
            });
            lookup.add(find);
            lookup.add(button("Bỏ chọn",false,dialog,() -> phone.setText("")));
            phone.addActionListener(e -> find.doClick());
            form.add(lookup);
            JPanel choices=row(WHITE);
            choices.setAlignmentX(Component.LEFT_ALIGNMENT);
            modes.add(earn);
            modes.add(spend);
            choices.add(earn);
            choices.add(spend);
            status.setPreferredSize(new Dimension(405,status.getPreferredSize().height));
            choices.add(status);
            form.add(choices);
            redemption.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel pointsLabel=label("Số điểm muốn dùng",14,INK,true);
            pointsLabel.setLabelFor(pointsToSpend);
            pointsToSpend.setToolTipText("Nhập số nguyên, ví dụ 10000.");
            redemption.add(pointsLabel);
            redemption.add(pointsToSpend);
            redemption.setVisible(false);
            form.add(redemption);
            earn.addActionListener(e -> redemption.setVisible(false));
            spend.addActionListener(e -> {
                redemption.setVisible(true);
                resetTotal();
                SwingUtilities.invokeLater(pointsToSpend::requestFocusInWindow);
            });
            pointsToSpend.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { resetTotal(); }
                @Override public void removeUpdate(DocumentEvent e) { resetTotal(); }
                @Override public void changedUpdate(DocumentEvent e) { resetTotal(); }
            });
            earn.setEnabled(false);
            spend.setEnabled(false);
            phone.getDocument().addDocumentListener(new DocumentListener() {
                private void changed() {
                    customer=null;
                    resetRedemption();
                    earn.setEnabled(false);
                    spend.setEnabled(false);
                    status.setText(" ");
                    status.setToolTipText(null);
                    resetTotal();
                }
                @Override public void insertUpdate(DocumentEvent e) { changed(); }
                @Override public void removeUpdate(DocumentEvent e) { changed(); }
                @Override public void changedUpdate(DocumentEvent e) { changed(); }
            });
        }

        private void resetTotal() {
            total.setText("Tổng phải trả  ·  Bấm Tính tổng để cập nhật");
            adjustments.setText(" ");
        }

        private void resetRedemption() {
            modes.clearSelection();
            redemption.setVisible(false);
            pointsToSpend.setText("");
        }

        void showCustomer(Row found) {
            customer=found;
            resetRedemption();
            resetTotal();
            earn.setEnabled(found != null);
            spend.setEnabled(found != null && found.l("points")>0);
            if (found == null) {
                status.setText("Chưa có khách hàng với số này.");
                status.setToolTipText(status.getText());
            } else {
                showBalance(found.l("points"));
            }
        }

        void showBalance(long points) {
            status.setText(LoyaltyPage.points(points)+" điểm  ·  "+customer.s("name"));
            status.setToolTipText(status.getText());
            spend.setEnabled(points>0);
        }

        Quote.Loyalty selection() {
            if (phone.getText().isBlank()) return null;
            require(customer!=null,"Xác nhận số điện thoại hoặc bấm Bỏ chọn để tiếp tục.");
            require(earn.isSelected() || spend.isSelected(),"Chọn tích điểm hoặc sử dụng điểm.");
            if (earn.isSelected()) return new Quote.Loyalty(customer.i("id"),Quote.LoyaltyMode.EARN);
            return new Quote.Loyalty(customer.i("id"),Quote.LoyaltyMode.SPEND,text(pointsToSpend,32));
        }
    }

    private Map<Integer,Integer> quantities(Map<Integer,JSpinner> boxes) throws java.text.ParseException {
        Map<Integer,Integer> result=new LinkedHashMap<>();
        for (var entry:boxes.entrySet()) {
            entry.getValue().commitEdit();
            int amount=(int)entry.getValue().getValue();
            if (amount>0) result.put(entry.getKey(),amount);
        }
        return result;
    }

    private boolean invoice(JDialog owner,BookingShow show,Set<String> seats,Map<Integer,Integer> food,Quote q,byte[] qr) {
        JPanel root=panel(new BorderLayout(12,10),WHITE);
        StringBuilder details=new StringBuilder();
        details.append(movie.s("title")).append('\n')
            .append(show.start().format(STAMP)).append("   Phòng ").append(show.room()).append("\n\n");
        details.append("GHẾ\n");
        for (Ticket item:q.tickets()) details.append(item.code()).append("   ").append(money(item.price())).append('\n');
        if (!q.food().isEmpty()) details.append("\nDỊCH VỤ\n");
        for (Food item:q.food()) details.append(item.quantity()).append(" × ").append(item.name()).append("   ").append(money(item.total())).append('\n');
        details.append("\nTiền vé   ").append(money(q.ticketTotal())).append("\nDịch vụ   ").append(money(q.foodTotal()));
        if (q.percent()>0) details.append("\nGiảm ").append(q.percent()).append("%   −").append(money(q.discount()));
        if (q.pointsEarned()>0) details.append("\nĐiểm sẽ tích   +").append(LoyaltyPage.points(q.pointsEarned()));
        if (q.pointsSpent()>0) details.append("\nTrừ ").append(LoyaltyPage.points(q.pointsSpent()))
            .append(" điểm   −").append(money(q.pointsSpent()));
        JTextArea text=new JTextArea(details.toString(),14,30);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        root.add(scroll(text),BorderLayout.CENTER);
        if (q.total()>0) {
            JPanel payment=column(WHITE);
            payment.add(picture(qr,253,253,"QR thanh toán"));
            payment.add(Box.createVerticalStrut(7));
            payment.add(label("Quét QR và nhập đúng số tiền.",13,MUTED,false));
            root.add(payment,BorderLayout.EAST);
        }
        root.add(label("Phải trả  "+money(q.total()),24,ACCENT,true),BorderLayout.NORTH);
        JPanel footer=row(WHITE);
        root.add(footer,BorderLayout.SOUTH);
        JDialog d=dialog(owner,"Hóa đơn thanh toán",root,740,460);
        boolean[] paid={false};
        footer.add(button(q.total()==0?"Xác nhận đơn 0 ₫":"Xác nhận đã thanh toán",true,d,() -> {
            int id=cinema.pay(desk.user,show.id(),seats,food,q);
            paid[0]=true;
            d.dispose();
            JOptionPane.showMessageDialog(owner,"Đã lưu hóa đơn #"+id+"  ·  "+money(q.total()));
        }));
        d.setVisible(true);
        return paid[0];
    }
}

