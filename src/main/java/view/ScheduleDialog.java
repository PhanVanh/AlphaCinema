package view;

import model.Row;
import model.User;
import model.Slot;
import model.Range;
import service.CinemaService;
import java.awt.*;
import java.time.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import static view.Ui.*;
import static service.CinemaService.*;

final class ScheduleDialog {
    private final CinemaService cinema;
    private final User user;
    private final Row movie;
    private final List<Slot> original;
    private final boolean editMode;
    private final List<Slot> draft = new ArrayList<>();
    private final Set<LocalDate> days = new TreeSet<>();
    private final Map<LocalDate,Set<Integer>> roomsByDate = new HashMap<>();
    private final JTable table = table("Ngày", "Phòng", "Bắt đầu", "Giờ kế tiếp", "Đã bán", "Trạng thái");
    private static final String ALL_DATES = "Tất cả ngày";
    private final JComboBox<String> filterDate = new JComboBox<>();
    private final JComboBox<LocalDate> showDate = new JComboBox<>();
    private final JComboBox<Integer> showRoom = new JComboBox<>();
    private final JSpinner hour = new JSpinner(new SpinnerNumberModel(12, 7, 23, 1));
    private final JSpinner minute = new JSpinner(new SpinnerNumberModel(0, 0, 59, 1));
    private final JTextArea gaps = new JTextArea(3,29);
    private final JPanel roomBar = panel(new FlowLayout(FlowLayout.LEFT, 4, 0), WHITE);
    private final JLabel selected = label(" ",13,MUTED,false);
    private YearMonth displayedMonth;
    private Set<LocalDate> availableDays = Set.of();
    private List<CinemaService.AvailableRange> availableToday = List.of();
    private CalendarPanel calendar;
    private JDialog dialog;
    private Slot editing;
    private boolean saved;

    ScheduleDialog(CinemaService cinema, User user, Row movie, boolean edit) throws Exception {
        this.cinema = cinema;
        this.user = user;
        this.movie = movie;
        this.editMode = edit;
        original = edit ? cinema.slots(movie.i("id")) : List.of();
        draft.addAll(original);
    }

    boolean show(Window owner) throws Exception {
        JPanel root = panel(new BorderLayout(14,12),BG);
        root.add(label(movie.s("title") + "  ·  Lập lịch chiếu",23,INK,true),BorderLayout.NORTH);
        YearMonth month = YearMonth.now();
        loadMonth(month);
        JPanel layout = panel(new GridLayout(1,2,14,0),BG);
        root.add(layout,BorderLayout.CENTER);
        JPanel left = panel(new BorderLayout(0,8),WHITE);
        left.setBorder(pad(12));
        calendar = new CalendarPanel(month,days,true,this::hasRoom,
            this::loadMonth, this::syncRooms);
        JScrollPane calendarScroll = scroll(calendar);
        calendarScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        left.add(calendarScroll,BorderLayout.CENTER);
        JPanel controls = column(WHITE);
        showDate.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focused) {
                Object text = value instanceof LocalDate day ? day.format(DATE) : value;
                return super.getListCellRendererComponent(list,text,index,selected,focused);
            }
        });
        JPanel dayRoom = panel(new GridLayout(1, 2, 10, 0), WHITE);
        dayRoom.add(form("Ngày chiếu",showDate));
        dayRoom.add(form("Phòng",showRoom));
        hour.setEditor(new JSpinner.NumberEditor(hour,"00"));
        minute.setEditor(new JSpinner.NumberEditor(minute,"00"));
        dayRoom.setAlignmentX(Component.LEFT_ALIGNMENT);
        controls.add(dayRoom);
        selected.setAlignmentX(Component.LEFT_ALIGNMENT);
        controls.add(selected);

        JPanel clock = panel(new FlowLayout(FlowLayout.LEFT, 5, 0), WHITE);
        clock.add(label("Giờ",14,INK,true));
        clock.add(hour);
        clock.add(label("Phút",14,INK,true));
        clock.add(minute);

        JPanel roomAndTime = panel(new FlowLayout(FlowLayout.LEFT, 0, 4), WHITE);
        roomAndTime.setAlignmentX(Component.LEFT_ALIGNMENT);
        roomAndTime.add(roomBar);
        roomAndTime.add(Box.createHorizontalStrut(12));
        roomAndTime.add(clock);
        controls.add(roomAndTime);
        controls.add(Box.createVerticalStrut(6));
        gaps.setEditable(false);
        gaps.setLineWrap(true);
        gaps.setWrapStyleWord(true);
        gaps.setForeground(RED);
        JScrollPane gapScroll = scroll(gaps);
        gapScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        gapScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE,79));
        controls.add(gapScroll);

        left.add(controls,BorderLayout.SOUTH);
        layout.add(left);
        JPanel right = panel(new BorderLayout(0,8),WHITE);
        right.setBorder(pad(12));
        JPanel scheduleHeader = column(WHITE);
        if (editMode) {
            TableRowSorter<TableModel> sorter = new TableRowSorter<>(table.getModel());
            for (int col = 0; col < table.getColumnCount(); col++) sorter.setSortable(col,false);
            table.setRowSorter(sorter);
            filterDate.addActionListener(e -> {
                String date = (String)filterDate.getSelectedItem();
                sorter.setRowFilter(date == null || ALL_DATES.equals(date) ? null : new RowFilter<>() {
                    @Override public boolean include(Entry<? extends TableModel, ? extends Integer> entry) {
                        return date.equals(entry.getStringValue(0));
                    }
                });
            });
            JPanel filter = form("Lọc suất theo ngày",filterDate);
            filter.setAlignmentX(Component.LEFT_ALIGNMENT);
            scheduleHeader.add(filter);
            scheduleHeader.add(Box.createVerticalStrut(6));
        }
        scheduleHeader.add(label("Các suất trong bản chỉnh sửa",16,INK,true));
        right.add(scheduleHeader,BorderLayout.NORTH);
        right.add(scroll(table),BorderLayout.CENTER);
        JPanel actions = row(WHITE);
        actions.add(button("Sửa suất",false,owner,this::edit));
        actions.add(button("Bỏ suất",false,owner,this::remove));
        right.add(actions,BorderLayout.SOUTH);
        layout.add(right);
        JPanel footer = row(BG);
        footer.add(button("Đặt lại",false,owner,this::reset));
        JButton apply = button("Thêm / cập nhật suất",false,owner,this::addTime);
        footer.add(apply);

        footer.add(button("Lưu lịch chiếu",true,owner,() -> {
            cinema.saveSlots(user,movie.i("id"),movie.i("minutes"),original,draft,editMode ? Set.of() : days);
            saved=true;
            dialog.dispose();
        }));
        root.add(footer,BorderLayout.SOUTH);
        GraphicsConfiguration display = owner.getGraphicsConfiguration();
        Rectangle screen = display.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(display);
        int width = Math.min(1110, screen.width - insets.left - insets.right);
        int height = Math.min(740, screen.height - insets.top - insets.bottom);
        dialog = dialog(owner,"Lịch chiếu",root,width,height);
        dialog.setMinimumSize(new Dimension(Math.min(width, 960), Math.min(height, 550)));
        dialog.getRootPane().setDefaultButton(apply);
        showDate.addActionListener(e -> run(dialog,this::refreshRooms));
        showRoom.addActionListener(e -> run(dialog,this::refreshPair));
        redraw();
        dialog.setVisible(true);
        return saved;
    }

    private List<CinemaService.AvailableRange> availability(LocalDate first, LocalDate last) throws Exception {
        return cinema.availability(movie.i("id"),movie.i("minutes"),first,last,original,
            draft.stream().filter(slot -> slot != editing).toList());
    }

    private void loadMonth(YearMonth month) throws Exception {
        Set<LocalDate> daysWithRoom = new HashSet<>();
        for (var interval : availability(month.atDay(1),month.atEndOfMonth())) {
            daysWithRoom.add(interval.day());
        }
        displayedMonth = month;
        availableDays = daysWithRoom;
    }

    private boolean hasRoom(LocalDate day) {
        return availableDays.contains(day);
    }

    private void syncRooms() throws Exception {
        LocalDate previous = (LocalDate)showDate.getSelectedItem();
        Set<LocalDate> displayedDates = new HashSet<>();
        for (int i=0; i<showDate.getItemCount(); i++) displayedDates.add(showDate.getItemAt(i));
        LocalDate activeDay = days.stream().filter(day -> !displayedDates.contains(day)).findFirst()
            .orElse(previous);
        DefaultComboBoxModel<LocalDate> dates = new DefaultComboBoxModel<>(days.toArray(LocalDate[]::new));
        if (activeDay != null && days.contains(activeDay)) dates.setSelectedItem(activeDay);
        showDate.setModel(dates);
        refreshRooms();
    }

    private void refreshRooms() throws Exception {
        LocalDate day = (LocalDate)showDate.getSelectedItem();
        Integer previous = (Integer)showRoom.getSelectedItem();
        Set<Integer> chosenRooms = day == null ? Set.of()
            : roomsByDate.computeIfAbsent(day,key -> new TreeSet<>());
        availableToday = day == null ? List.of() : availability(day,day);
        selected.setText(day == null ? "Chọn ngày trên lịch để cài phòng" : "Chọn phòng cho ngày " + day.format(DATE));
        roomBar.removeAll();
        DefaultComboBoxModel<Integer> options = new DefaultComboBoxModel<>();
        for (int room = 1; room <= 5; room++) {
            int roomId = room;
            boolean checked = chosenRooms.contains(roomId);
            boolean available = availableToday.stream().anyMatch(interval -> interval.room() == roomId);
            JToggleButton button = new JToggleButton("P" + roomId,checked);
            button.setMargin(new Insets(4, 8, 4, 8));
            button.setEnabled(available || checked);
            button.addActionListener(e -> run(dialog,() -> {
                if (button.isSelected()) chosenRooms.add(roomId);
                else chosenRooms.remove(roomId);
                refreshRooms();
            }));
            roomBar.add(button);
            if (checked && available) options.addElement(roomId);
        }
        if (previous != null && options.getIndexOf(previous) >= 0) options.setSelectedItem(previous);
        showRoom.setModel(options);
        roomBar.revalidate();
        roomBar.repaint();
        refreshPair();
    }

    private void refreshPair() throws Exception {
        LocalDate day = (LocalDate)showDate.getSelectedItem();
        Integer room = (Integer)showRoom.getSelectedItem();
        if (day == null || room == null) {
            gaps.setText("Chọn ngày trên lịch và ít nhất một phòng còn giờ trống.");
            return;
        }
        List<Range> spans = availableToday.stream().filter(interval -> interval.room() == room)
            .map(CinemaService.AvailableRange::range).toList();
        StringJoiner notice = new StringJoiner(", ");
        for (Range span : spans) {
            String start = LocalTime.ofSecondOfDay(span.first()*60L).format(TIME);
            String end = LocalTime.ofSecondOfDay(span.last()*60L).format(TIME);
            notice.add(span.first() == span.last() ? start : start + "–" + end);
        }
        gaps.setText(spans.isEmpty() ? "Không còn giờ trống cho phim này ở phòng " + room + "." : "Giờ có thể cài ở phòng " + room + ": " + notice);
        gaps.setCaretPosition(0);
    }

    private void addTime() throws Exception {
        LocalDate day = (LocalDate)showDate.getSelectedItem();
        Integer room = (Integer)showRoom.getSelectedItem();
        require(day != null && room != null,"Chọn ngày và phòng chiếu.");
        try {
            hour.commitEdit();
            minute.commitEdit();
        } catch (java.text.ParseException ex) {
            throw new IllegalArgumentException("Nhập giờ từ 07 đến 23 và phút từ 00 đến 59.");
        }
        LocalTime time = LocalTime.of((Integer)hour.getValue(),(Integer)minute.getValue());
        LocalDateTime start = day.atTime(time);
        Slot slot = cinema.previewSlot(user,movie.i("id"),movie.i("minutes"),room,start,original,draft,editing);
        if (editing != null) draft.remove(editing);
        draft.add(slot);
        editing = null;
        redraw();
    }

    private void edit() throws Exception {
        Slot s = draft.get(selected(table));
        cinema.checkEditable(user,s);
        editing = s;
        days.add(s.start().toLocalDate());
        roomsByDate.computeIfAbsent(s.start().toLocalDate(),key -> new TreeSet<>()).add(s.room());
        hour.setValue(s.start().getHour());
        minute.setValue(s.start().getMinute());
        redraw();
        showDate.setSelectedItem(s.start().toLocalDate());
        refreshRooms();
        showRoom.setSelectedItem(s.room());
        ((JSpinner.DefaultEditor)hour.getEditor()).getTextField().requestFocusInWindow();
    }

    private void remove() throws Exception {
        Slot s = draft.get(selected(table));
        cinema.checkEditable(user,s);
        draft.remove(s);
        editing = null;
        hour.setValue(12);
        minute.setValue(0);
        redraw();
    }

    private void reset() throws Exception {
        draft.clear();
        draft.addAll(original);
        days.clear();
        roomsByDate.clear();
        editing = null;
        hour.setValue(12);
        minute.setValue(0);
        redraw();
    }

    private void redraw() throws Exception {
        draft.sort(Comparator.comparing(Slot::start).thenComparingInt(Slot::room));
        clearTable(table);
        for (Slot s : draft) {
            tableRow(table,s.start().format(DATE),"P"+s.room(),s.start().format(TIME),
                s.end().format(s.end().toLocalDate().equals(s.start().toLocalDate()) ? TIME : STAMP),
                s.sold(),s.locked() ? "Đã khóa" : "Mở");
        }
        if (editMode) {
            String previous = (String)filterDate.getSelectedItem();
            DefaultComboBoxModel<String> dates = new DefaultComboBoxModel<>();
            dates.addElement(ALL_DATES);
            draft.stream().map(slot -> slot.start().toLocalDate()).distinct()
                .map(day -> day.format(DATE)).forEach(dates::addElement);
            if (previous != null && dates.getIndexOf(previous) >= 0) dates.setSelectedItem(previous);
            filterDate.setModel(dates);
            filterDate.setSelectedItem(dates.getSelectedItem());
        }
        loadMonth(displayedMonth);
        calendar.refresh();
        syncRooms();
    }
}

