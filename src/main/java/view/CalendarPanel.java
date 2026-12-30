package view;

import java.awt.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import javax.swing.*;
import static view.Ui.*;

final class CalendarPanel extends JPanel {
    interface MonthAction { void load(YearMonth month) throws Exception; }
    private YearMonth month;
    private final Set<LocalDate> selected;
    private final boolean multiple;
    private final Predicate<LocalDate> available;
    private final MonthAction onMonth;
    private final Ui.Action onSelect;
    private final JPanel grid = panel(new GridLayout(7,7,4,4),WHITE);
    private final JLabel title = label("",16,INK,true);

    CalendarPanel(YearMonth month, Set<LocalDate> selected, boolean multiple, Predicate<LocalDate> available,
                  MonthAction onMonth, Ui.Action onSelect) {
        super(new BorderLayout(0,6));
        this.month = month;
        this.selected = selected;
        this.multiple = multiple;
        this.available = available;
        this.onMonth = onMonth;
        this.onSelect = onSelect;
        setBackground(WHITE);
        JPanel heading = panel(new BorderLayout(6,0),WHITE);
        heading.add(button("‹",false,this,() -> shift(-1)), BorderLayout.WEST);
        title.setHorizontalAlignment(SwingConstants.CENTER);
        heading.add(title,BorderLayout.CENTER);
        heading.add(button("›",false,this,() -> shift(1)), BorderLayout.EAST);
        add(heading,BorderLayout.NORTH);
        add(grid,BorderLayout.CENTER);
        refresh();
    }

    private void shift(int delta) throws Exception {
        YearMonth next = month.plusMonths(delta);
        onMonth.load(next);
        month = next;
        refresh();
    }

    void refresh() {
        title.setText(month.format(DateTimeFormatter.ofPattern("'Tháng' MM / uuuu", Locale.ROOT)));
        grid.removeAll();
        for (String heading : new String[]{"T2","T3","T4","T5","T6","T7","CN"}) {
            JLabel day = label(heading,12,MUTED,true);
            day.setHorizontalAlignment(SwingConstants.CENTER);
            grid.add(day);
        }
        int offset = month.atDay(1).getDayOfWeek().getValue()-1;
        for (int cell=0; cell<42; cell++) {
            int number = cell-offset+1;
            if (number < 1 || number > month.lengthOfMonth()) {
                grid.add(new JLabel());
                continue;
            }
            LocalDate day = month.atDay(number);
            JButton item = new JButton(Integer.toString(number));
            item.setMargin(new Insets(3,2,3,2));
            item.setFocusPainted(false);
            item.setOpaque(true);
            item.setBackground(selected.contains(day) ? ACCENT : BG);
            item.setForeground(selected.contains(day) ? WHITE : INK);
            item.setEnabled(available.test(day) || selected.contains(day));
            item.setToolTipText(day.format(DATE));
            item.addActionListener(e -> run(this, () -> {
                if (multiple && selected.contains(day)) selected.remove(day);
                else {
                    if (!multiple) selected.clear();
                    selected.add(day);
                }
                refresh();
                onSelect.run();
            }));
            grid.add(item);
        }
        revalidate();
        repaint();
    }
}

