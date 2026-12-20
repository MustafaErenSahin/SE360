package ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingConstants;

// A button that shows a date; clicking it opens a small month calendar.
// Only days from minDate to maxDate can be picked (others are grayed out).
public class DatePickerButton extends JButton {

    private static final DateTimeFormatter LABEL_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy, EEE",
            Locale.ENGLISH);
    private static final Color SELECTED = new Color(33, 37, 41);
    private static final Color TODAY = new Color(25, 135, 84);

    private final LocalDate minDate;
    private final LocalDate maxDate;
    private LocalDate selected;
    private YearMonth shownMonth; // the month the popup is showing right now
    private final JPopupMenu popup = new JPopupMenu();

    public DatePickerButton(LocalDate start, LocalDate minDate, LocalDate maxDate) {
        this.minDate = minDate;
        this.maxDate = maxDate;
        this.selected = start;
        setHorizontalAlignment(SwingConstants.LEFT);
        updateText();

        addActionListener(e -> {
            shownMonth = YearMonth.from(selected); // open on the selected month
            rebuildCalendar();
            // right under the button, right edges lined up (so it stays inside the window)
            popup.show(this, getWidth() - popup.getPreferredSize().width, getHeight());
        });
    }

    public LocalDate getDate() {
        return selected;
    }

    public void setDate(LocalDate date) {
        selected = date;
        updateText();
    }

    private void updateText() {
        setText(selected.format(LABEL_FORMAT));
    }

    // Draws the popup again: header (< December 2026 >), weekday names, day buttons
    private void rebuildCalendar() {
        popup.removeAll();
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        // Header with previous / next month arrows
        JButton prev = smallButton("<");
        JButton next = smallButton(">");
        prev.setEnabled(shownMonth.isAfter(YearMonth.from(minDate)));
        next.setEnabled(shownMonth.isBefore(YearMonth.from(maxDate)));
        prev.addActionListener(e -> {
            shownMonth = shownMonth.minusMonths(1);
            rebuildCalendar();
        });
        next.addActionListener(e -> {
            shownMonth = shownMonth.plusMonths(1);
            rebuildCalendar();
        });

        JLabel title = new JLabel(shownMonth.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                + " " + shownMonth.getYear(), SwingConstants.CENTER);
        title.setFont(title.getFont().deriveFont(Font.BOLD));

        JPanel header = new JPanel(new BorderLayout());
        header.add(prev, BorderLayout.WEST);
        header.add(title, BorderLayout.CENTER);
        header.add(next, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);

        // 7 columns: Mon ... Sun
        JPanel grid = new JPanel(new GridLayout(0, 7, 2, 2));
        for (DayOfWeek d : DayOfWeek.values()) {
            JLabel l = new JLabel(d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), SwingConstants.CENTER);
            l.setForeground(Color.GRAY);
            grid.add(l);
        }

        // Empty cells before day 1 (e.g. if the 1st is a Tuesday, one empty cell)
        int emptyCells = shownMonth.atDay(1).getDayOfWeek().getValue() - 1;
        for (int i = 0; i < emptyCells; i++) {
            grid.add(new JLabel());
        }

        for (int day = 1; day <= shownMonth.lengthOfMonth(); day++) {
            LocalDate date = shownMonth.atDay(day);
            JButton b = smallButton(String.valueOf(day));
            b.setEnabled(!date.isBefore(minDate) && !date.isAfter(maxDate));
            if (date.equals(selected)) {
                b.setBackground(SELECTED);
                b.setForeground(Color.WHITE);
                b.setOpaque(true);
            } else if (date.equals(LocalDate.now())) {
                b.setForeground(TODAY);
            }
            b.addActionListener(e -> {
                setDate(date);
                popup.setVisible(false);
            });
            grid.add(b);
        }
        panel.add(grid, BorderLayout.CENTER);

        popup.add(panel);
        popup.pack();
    }

    private JButton smallButton(String text) {
        JButton b = new JButton(text);
        b.setMargin(new Insets(2, 4, 2, 4));
        b.setFocusPainted(false);
        return b;
    }
}
