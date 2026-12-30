package view;

import model.Row;
import service.CinemaService.EmployeeDirectory;
import service.CinemaService.EmployeeWeek;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.Month;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import static view.Ui.*;

final class EmployeePage {
    private static final String[] DAYS={"T2","T3","T4","T5","T6","T7","CN"};
    private static final DateTimeFormatter SHORT_DATE=DateTimeFormatter.ofPattern("dd/MM");
    private final MainFrame desk;
    private final JPanel weekPanel=panel(new BorderLayout(),BG);
    private final JPanel directoryPanel=panel(new BorderLayout(0,8),BG);
    private final JTable employeeTable=table("Họ tên","Ngày sinh","Số điện thoại","Email","Chức vụ");
    private final JTextField nameFilter=new JTextField(18);
    private final JComboBox<Option> roleFilter=new JComboBox<>();
    private final JLabel employeeCount=label("",13,MUTED,false);
    private final JPanel overtimePanel=panel(new BorderLayout(0,8),BG);
    private final JLabel interval=label("",16,INK,true);
    private EmployeeDirectory directory;
    private LocalDate currentWeek;

    EmployeePage(MainFrame desk) {
        this.desk=desk;
    }

    void show() throws Exception {
        reloadDirectory();
        addDirectoryFilters();
        reloadWeek(null);
        JTabbedPane tabs=new JTabbedPane();
        tabs.addTab("Lịch làm việc",weekPanel);
        tabs.addTab("Danh sách nhân viên",directoryPanel);
        tabs.addTab("Tăng ca",overtimePanel);
        JPanel content=panel(new BorderLayout(0,6),BG);
        content.add(weekNavigation(),BorderLayout.NORTH);
        content.add(tabs,BorderLayout.CENTER);
        tabs.addChangeListener(e -> content.getComponent(0).setVisible(tabs.getSelectedComponent()!=directoryPanel));
        desk.page("Quản lý nhân viên",content,greenButton("Thêm nhân viên",desk.frame,() -> {
            if (addEmployee()) {
                reloadDirectory();
                reloadWeek(currentWeek);
            }
        }));
    }

    private void addDirectoryFilters() {
        JPanel filters=row(BG);
        JLabel nameLabel=label("Tìm theo tên",14,INK,true);
        nameLabel.setLabelFor(nameFilter);
        filters.add(nameLabel);
        filters.add(nameFilter);
        JLabel roleLabel=label("Chức vụ",14,INK,true);
        roleLabel.setLabelFor(roleFilter);
        filters.add(roleLabel);
        roleFilter.addItem(new Option("","Tất cả chức vụ"));
        directory.roles().forEach(role -> roleFilter.addItem(new Option(role.s("code"),role.s("name"))));
        filters.add(roleFilter);
        JButton search=greenButton("Tìm",desk.frame,this::reloadDirectory);
        filters.add(search);
        filters.add(greenButton("Xóa lọc",desk.frame,() -> {
            nameFilter.setText("");
            if (roleFilter.getSelectedIndex()==0) reloadDirectory();
            else roleFilter.setSelectedIndex(0);
        }));
        filters.add(employeeCount);
        nameFilter.addActionListener(e -> search.doClick());
        roleFilter.addActionListener(e -> Ui.run(desk.frame,this::reloadDirectory));
        employeeTable.getColumnModel().getColumn(0).setPreferredWidth(190);
        employeeTable.getColumnModel().getColumn(3).setPreferredWidth(215);
        directoryPanel.add(filters,BorderLayout.NORTH);
        directoryPanel.add(scroll(employeeTable),BorderLayout.CENTER);
    }

    private void reloadDirectory() throws Exception {
        Option selectedRole=(Option)roleFilter.getSelectedItem();
        directory=desk.cinema.employees(desk.user,text(nameFilter,120),selectedRole==null ? "" : selectedRole.code());
        clearTable(employeeTable);
        for (Row employee:directory.employees()) {
            tableRow(employeeTable,employee.s("name"),employee.date("birth_date").format(DATE),employee.s("phone"),
                employee.s("email"),employee.s("role_name"));
        }
        int count=directory.employees().size();
        employeeCount.setText(count==0 ? "Không tìm thấy nhân viên" : count+" nhân viên");
    }

    private boolean addEmployee() {
        JTextField name=new JTextField(24);
        BirthDatePicker birth=new BirthDatePicker();
        JTextField phone=new JTextField(24);
        JTextField email=new JTextField(24);
        JComboBox<Option> role=new JComboBox<>(directory.roles().stream()
            .map(row -> new Option(row.s("code"),row.s("name"))).toArray(Option[]::new));
        role.setSelectedIndex(-1);
        JPanel content=panel(new BorderLayout(0,10),WHITE);
        content.add(form("Họ tên",name,"Ngày sinh",birth,"Số điện thoại",phone,
            "Email",email,"Chức vụ",role),BorderLayout.CENTER);
        JPanel actions=row(WHITE);
        content.add(actions,BorderLayout.SOUTH);
        JDialog dialog=dialog(desk.frame,"Thêm nhân viên",content,540,330);
        boolean[] saved={false};
        JButton save=greenButton("Lưu nhân viên",dialog,() -> {
            Option selectedRole=(Option)role.getSelectedItem();
            desk.cinema.addEmployee(desk.user,name.getText(),birth.value().format(DATE),text(phone,80),email.getText(),
                selectedRole==null ? "" : selectedRole.code());
            saved[0]=true;
            dialog.dispose();
        });
        actions.add(save);
        actions.add(greenButton("Đóng",dialog,dialog::dispose));
        dialog.getRootPane().setDefaultButton(save);
        dialog.setVisible(true);
        return saved[0];
    }

    private static JButton greenButton(String title,Component owner,Ui.Action action) {
        JButton button=Ui.button(title,true,owner,action);
        button.addPropertyChangeListener("enabled",e -> button.setBackground(button.isEnabled() ? ACCENT : LIGHT));
        return button;
    }

    private JPanel weekNavigation() {
        JPanel navigation=row(BG);
        navigation.add(greenButton("Tuần trước",desk.frame,() -> reloadWeek(currentWeek.minusWeeks(1))));
        navigation.add(interval);
        navigation.add(greenButton("Tuần sau",desk.frame,() -> reloadWeek(currentWeek.plusWeeks(1))));
        navigation.add(greenButton("Tuần này",desk.frame,() -> reloadWeek(null)));
        navigation.add(greenButton("Làm mới",desk.frame,() -> reloadWeek(currentWeek)));
        navigation.add(greenButton("Lịch sử thay đổi ca",desk.frame,() ->
            AuditHistory.shifts(desk.frame,desk.cinema.employeeShiftHistory(desk.user,currentWeek))));
        return navigation;
    }

    private void reloadWeek(LocalDate anchor) throws Exception {
        EmployeeWeek week=desk.cinema.employeeWeek(desk.user,anchor);
        currentWeek=week.start();
        interval.setText(week.start().format(DATE)+" – "+week.end().format(DATE));
        showWeek(week);
        showOvertime(week);
    }

    private void showWeek(EmployeeWeek week) {
        JLabel instruction=label(week.days().isEmpty() ? "Thêm nhân viên để bắt đầu xếp ca."
            : "Bấm vào ô của một ngày để xếp hoặc sửa ca.",13,MUTED,false);
        instruction.setBorder(pad(8));

        String[] headers=new String[8];
        headers[0]="Nhân viên";
        for (int i=0;i<DAYS.length;i++) headers[i+1]=DAYS[i]+" · "+week.start().plusDays(i).format(SHORT_DATE);
        JTable grid=table(headers);
        grid.setCellSelectionEnabled(true);
        grid.setRowHeight(51);
        grid.setIntercellSpacing(new Dimension(4,3));
        grid.setShowGrid(false);
        grid.getColumnModel().getColumn(0).setPreferredWidth(166);
        for (int i=1;i<headers.length;i++) grid.getColumnModel().getColumn(i).setPreferredWidth(100);
        grid.setDefaultRenderer(Object.class,new ShiftRenderer());
        JTable totals=table("Nhân viên","Giờ theo ca","Giờ tăng ca","Tổng giờ làm");
        totals.getColumnModel().getColumn(0).setPreferredWidth(245);

        Map<Integer,List<Row>> grouped=new LinkedHashMap<>();
        for (Row day:week.days()) grouped.computeIfAbsent(day.i("employee_id"),id -> new ArrayList<>()).add(day);
        for (List<Row> days:grouped.values()) {
            Row employee=days.get(0);
            Object[] values=new Object[8];
            values[0]=new EmployeeLabel(employee.s("name"),employee.s("role_name"));
            for (Row day:days) values[day.i("day_index")+1]=new DayCell(day);
            tableRow(grid,values);
            tableRow(totals,employee.s("name"),duration(employee.i("week_regular_minutes")),
                duration(employee.i("week_extra_minutes")),duration(employee.i("week_minutes")));
        }

        grid.addMouseListener(new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount()==1 && SwingUtilities.isLeftMouseButton(e)) {
                    openShift(grid,grid.rowAtPoint(e.getPoint()),grid.columnAtPoint(e.getPoint()),week);
                }
            }
        });
        grid.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"editShift");
        grid.getActionMap().put("editShift",new AbstractAction(){
            @Override public void actionPerformed(ActionEvent e) {
                openShift(grid,grid.getSelectedRow(),grid.getSelectedColumn(),week);
            }
        });

        JPanel summary=panel(new BorderLayout(0,6),BG);
        summary.add(label("Tổng giờ làm việc theo lịch",17,INK,true),BorderLayout.NORTH);
        summary.add(scroll(totals),BorderLayout.CENTER);
        JScrollPane calendar=scroll(grid);
        calendar.setMinimumSize(new Dimension(100,130));
        summary.setMinimumSize(new Dimension(100,105));
        JSplitPane sections=new JSplitPane(JSplitPane.VERTICAL_SPLIT,calendar,summary);
        sections.setResizeWeight(.68);
        sections.setDividerSize(7);
        sections.setBorder(null);
        sections.setContinuousLayout(true);
        weekPanel.removeAll();
        weekPanel.add(instruction,BorderLayout.NORTH);
        weekPanel.add(sections,BorderLayout.CENTER);
        weekPanel.revalidate();
        weekPanel.repaint();
        SwingUtilities.invokeLater(() -> sections.setDividerLocation(.68));
    }

    private void openShift(JTable grid,int row,int column,EmployeeWeek week) {
        if (row<0 || column<1) return;
        DayCell cell=(DayCell)grid.getValueAt(row,column);
        if (cell!=null && editShift(cell.day(),week.shifts())) {
            Ui.run(desk.frame,() -> reloadWeek(week.start()));
        }
    }

    private boolean editShift(Row day,List<Row> shiftTypes) {
        JComboBox<Option> shift=new JComboBox<>(shiftTypes.stream().map(row ->
            new Option(row.s("code"),shiftDescription(row))).toArray(Option[]::new));
        shift.setSelectedIndex(-1);
        for (int i=0;i<shift.getItemCount();i++) {
            if (shift.getItemAt(i).code().equals(day.s("shift_code"))) shift.setSelectedIndex(i);
        }
        int previousFinish=overtimeEnd(day);

        JPanel content=panel(new BorderLayout(0,10),WHITE);
        content.add(label(day.s("name")+"  ·  "+day.date("work_day").format(DATE),17,INK,true),BorderLayout.NORTH);
        content.add(form("Loại ca",shift),BorderLayout.CENTER);
        JPanel actions=row(WHITE);
        content.add(actions,BorderLayout.SOUTH);
        JDialog dialog=dialog(desk.frame,"Xếp ca làm",content,570,220);
        boolean[] saved={false};
        JButton save=greenButton("Lưu ca",dialog,() -> {
            Option choice=(Option)shift.getSelectedItem();
            String code=choice==null ? "" : choice.code();
            if (!code.equals(day.s("shift_code")) || code.isEmpty()) {
                if (previousFinish>=0 && !confirm(dialog,"Đổi loại ca",
                    "Đổi loại ca sẽ bỏ giờ tăng ca đã lưu của ngày này.","Đổi ca")) return;
                desk.cinema.saveEmployeeShift(desk.user,day.i("employee_id"),day.date("work_day"),
                    code,"",false,day.s("shift_code"),previousFinish);
                saved[0]=true;
            }
            dialog.dispose();
        });
        actions.add(save);
        if (hasWorkingShift(day)) actions.add(greenButton("Tăng ca…",dialog,() -> {
            if (editOvertime(dialog,List.of(day),true)) {
                saved[0]=true;
                dialog.dispose();
            }
        }));
        actions.add(greenButton("Đóng",dialog,dialog::dispose));
        dialog.getRootPane().setDefaultButton(save);
        dialog.setVisible(true);
        return saved[0];
    }

    private void showOvertime(EmployeeWeek week) {
        JTable overtime=table("Nhân viên","Ngày làm","Ca","Kết thúc ca","Kết thúc thực tế","Giờ tăng ca");
        overtime.getColumnModel().getColumn(0).setPreferredWidth(170);
        List<Row> recorded=week.days().stream().filter(day -> day.i("extra_minutes")>0).toList();
        List<Row> available=week.days().stream()
            .filter(day -> hasWorkingShift(day) && day.i("extra_minutes")==0).toList();
        for (Row day:recorded) {
            tableRow(overtime,day.s("name"),day.date("work_day").format(DATE),day.s("shift_name"),
                finishLabel(day.i("scheduled_end")),finishLabel(day.i("overtime_end")),duration(day.i("extra_minutes")));
        }
        JPanel actions=row(BG);
        JButton add=greenButton("Thêm tăng ca",desk.frame,() -> {
            if (editOvertime(desk.frame,available,false)) reloadWeek(week.start());
        });
        add.setEnabled(!available.isEmpty());
        actions.add(add);
        JButton edit=greenButton("Sửa tăng ca",desk.frame,() -> {
            Row day=recorded.get(overtime.convertRowIndexToModel(selected(overtime)));
            if (editOvertime(desk.frame,List.of(day),true)) reloadWeek(week.start());
        });
        edit.setEnabled(false);
        overtime.getSelectionModel().addListSelectionListener(e -> edit.setEnabled(overtime.getSelectedRow()>=0));
        actions.add(edit);
        if (recorded.isEmpty()) actions.add(label("Tuần này chưa có tăng ca.",13,MUTED,false));
        overtimePanel.removeAll();
        overtimePanel.add(actions,BorderLayout.NORTH);
        overtimePanel.add(scroll(overtime),BorderLayout.CENTER);
        overtimePanel.revalidate();
        overtimePanel.repaint();
    }

    private boolean editOvertime(Window owner,List<Row> shifts,boolean fixedShift) {
        JComboBox<OvertimeOption> assignment=new JComboBox<>(shifts.stream()
            .map(OvertimeOption::new).toArray(OvertimeOption[]::new));
        assignment.setEnabled(!fixedShift);
        JTextField finish=new JTextField(10);
        JCheckBox nextDay=new JCheckBox("Ngày hôm sau");
        JLabel scheduled=label("",13,MUTED,false);
        Runnable displayShift=() -> {
            OvertimeOption choice=(OvertimeOption)assignment.getSelectedItem();
            if (choice==null) return;
            int end=overtimeEnd(choice.day());
            finish.setText(end<0 ? "" : clock(end));
            nextDay.setSelected(end>=1440);
            scheduled.setText(finishLabel(choice.day().i("scheduled_end")));
        };
        assignment.addActionListener(e -> displayShift.run());
        displayShift.run();

        JPanel content=panel(new BorderLayout(0,10),WHITE);
        JPanel actual=row(WHITE);
        actual.add(finish);
        actual.add(nextDay);
        JPanel fields=column(WHITE);
        JPanel inputs=form("Nhân viên và ngày",assignment,"Kết thúc ca chuẩn",scheduled,"Kết thúc thực tế",actual);
        inputs.setAlignmentX(Component.LEFT_ALIGNMENT);
        fields.add(inputs);
        JLabel note=label("Ca tối tự nhận 01:30 là hôm sau. Xóa giờ để bỏ tăng ca.",13,MUTED,false);
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        note.setBorder(pad(4));
        fields.add(note);
        content.add(fields,BorderLayout.CENTER);
        JPanel actions=row(WHITE);
        content.add(actions,BorderLayout.SOUTH);
        JDialog dialog=dialog(owner,"Ghi tăng ca",content,665,280);
        boolean[] saved={false};
        JButton save=greenButton("Lưu tăng ca",dialog,() -> {
            OvertimeOption choice=(OvertimeOption)assignment.getSelectedItem();
            if (choice==null) return;
            Row day=choice.day();
            desk.cinema.saveEmployeeOvertime(desk.user,day.i("employee_id"),day.date("work_day"),
                day.s("shift_code"),text(finish,32),nextDay.isSelected(),overtimeEnd(day));
            saved[0]=true;
            dialog.dispose();
        });
        actions.add(save);
        actions.add(greenButton("Đóng",dialog,dialog::dispose));
        dialog.getRootPane().setDefaultButton(save);
        dialog.setVisible(true);
        return saved[0];
    }

    private static boolean hasWorkingShift(Row day) {
        return !day.missing("shift_code") && !"OFF".equals(day.s("shift_code"));
    }

    private static int overtimeEnd(Row day) {
        return day.missing("overtime_end") ? -1 : day.i("overtime_end");
    }

    private static String finishLabel(int minutes) {
        return clock(minutes)+(minutes>=1440 ? " hôm sau" : "");
    }

    private static String shiftDescription(Row shift) {
        if ("OFF".equals(shift.s("code"))) return shift.s("name");
        String hours=clock(shift.i("start_minute"))+"–"+clock(shift.i("end_minute"));
        if (shift.i("break_minutes")>0) hours+=", nghỉ "+duration(shift.i("break_minutes"));
        return shift.s("name")+" ("+hours+")";
    }

    private static String clock(int minutes) {
        return String.format(Locale.ROOT,"%02d:%02d",(minutes/60)%24,minutes%60);
    }

    private static String duration(int minutes) {
        return minutes/60+" giờ"+(minutes%60==0 ? "" : " "+minutes%60+" phút");
    }

    private static final class BirthDatePicker extends JPanel {
        private final JComboBox<Integer> day=picker("Ngày",1,31);
        private final JComboBox<Integer> month=picker("Tháng",1,12);
        private final JComboBox<Integer> year=picker("Năm",LocalDate.now().getYear(),1);

        BirthDatePicker() {
            super(new GridLayout(1,3,8,0));
            setBackground(WHITE);
            add(day);
            add(month);
            add(year);
            month.addActionListener(e -> updateDays());
            year.addActionListener(e -> updateDays());
        }

        private void updateDays() {
            Integer selectedDay=(Integer)day.getSelectedItem();
            Integer selectedMonth=(Integer)month.getSelectedItem();
            Integer selectedYear=(Integer)year.getSelectedItem();
            int lastDay=selectedMonth==null ? 31
                : Month.of(selectedMonth).length(selectedYear==null || Year.isLeap(selectedYear));
            if (day.getItemCount()==lastDay) return;
            day.setModel(numbers(1,lastDay));
            day.setSelectedItem(selectedDay!=null && selectedDay<=lastDay ? selectedDay : null);
        }

        LocalDate value() {
            Integer selectedDay=(Integer)day.getSelectedItem();
            Integer selectedMonth=(Integer)month.getSelectedItem();
            Integer selectedYear=(Integer)year.getSelectedItem();
            if (selectedDay==null || selectedMonth==null || selectedYear==null) {
                throw new IllegalArgumentException("Chọn đủ ngày, tháng và năm sinh.");
            }
            return LocalDate.of(selectedYear,selectedMonth,selectedDay);
        }

        private static JComboBox<Integer> picker(String title,int first,int last) {
            JComboBox<Integer> field=new JComboBox<>(numbers(first,last));
            field.setSelectedIndex(-1);
            field.setMaximumRowCount(12);
            field.getAccessibleContext().setAccessibleName(title+" sinh");
            field.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,
                        boolean selected,boolean focused) {
                    return super.getListCellRendererComponent(list,value==null ? title : value,index,selected,focused);
                }
            });
            return field;
        }

        private static DefaultComboBoxModel<Integer> numbers(int first,int last) {
            Integer[] values=new Integer[Math.abs(last-first)+1];
            int step=first<=last ? 1 : -1;
            for (int i=0;i<values.length;i++) values[i]=first+i*step;
            var model=new DefaultComboBoxModel<>(values);
            model.setSelectedItem(null);
            return model;
        }
    }

    private record Option(String code,String name) {
        @Override public String toString() { return name; }
    }

    private record OvertimeOption(Row day) {
        @Override public String toString() {
            return day.date("work_day").format(DATE)+" · "+day.s("name")+" · "+day.s("shift_name");
        }
    }

    private record EmployeeLabel(String name,String role) {}
    private record DayCell(Row day) {}

    private static final class ShiftRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable table,Object value,boolean selected,
                boolean focused,int row,int column) {
            super.getTableCellRendererComponent(table,"",selected,focused,row,column);
            setToolTipText(null);
            setHorizontalAlignment(column==0 ? LEFT : CENTER);
            setForeground(INK);
            if (value instanceof EmployeeLabel employee) {
                setText("<html><b>"+escape(employee.name())+"</b><br>"+escape(employee.role())+"</html>");
                setBackground(selected ? LIGHT : WHITE);
                setToolTipText(employee.name());
            } else if (value instanceof DayCell cell) {
                Row day=cell.day();
                String code=day.s("shift_code");
                String title=code.isEmpty() ? "Chưa xếp" : day.s("shift_name");
                setText(title);
                if (!selected) setBackground(color(code));
                if (code.isEmpty()) setForeground(MUTED);
            }
            return this;
        }

        private static Color color(String code) {
            return switch (code) {
                case "MORNING" -> new Color(0xffedc7);
                case "AFTERNOON" -> new Color(0xd9efe3);
                case "EVENING" -> new Color(0xdfe8fb);
                case "MORN_AFT" -> new Color(0xf9e2ce);
                case "AFT_EVE" -> new Color(0xe6dff5);
                case "OFFICE" -> new Color(0xd8edf0);
                case "OFF" -> new Color(0xe6e8ec);
                default -> new Color(0xf3f5f7);
            };
        }

        private static String escape(String value) {
            return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
        }
    }
}
