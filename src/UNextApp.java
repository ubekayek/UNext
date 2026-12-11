import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

public class UNextApp extends JFrame {

    // ------------------------------------------------------------------
    // Enums
    // ------------------------------------------------------------------

    enum Status {
        PENDING,      // waiting for doctor to accept / decline
        WAITING,      // accepted, appointment is TODAY -> can be called
        SCHEDULED,    // accepted, appointment is on a FUTURE day -> stored only, cannot be called
        SERVING,
        COMPLETED,
        CANCELLED,
        DECLINED      // doctor declined the request
    }

    /** Priority depends on the patient's checkup condition. HIGH is served first. */
    enum Priority {
        HIGH("High"), AVERAGE("Average"), LOW("Low");

        private final String label;

        Priority(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    enum ConsultMode {
        FACE_TO_FACE("Face-to-Face"), ONLINE("Online Meeting");

        private final String label;

        ConsultMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Doctor availability. OFFLINE doctors cannot receive new bookings. */
    enum DocStatus {
        AVAILABLE("Available"), OFFLINE("Offline / Not Available");

        private final String label;

        DocStatus(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    // ------------------------------------------------------------------
    // Constants
    // ------------------------------------------------------------------

    static final String[] SERVICES = {
            "General Checkup",
            "Follow-up Consultation",
            "Vaccination",
            "Laboratory / Diagnostic Test"
    };

    static final String[] DOCTORS = {
            "Dr. Santos - General Medicine",
            "Dr. Reyes - Pediatrics",
            "Dr. Cruz - Internal Medicine",
            "Dr. Bautista - Family Medicine"
    };

    /** Checkup condition chosen by the patient -> priority level. */
    static final String[] CONDITIONS = {
            "Severe / urgent symptoms",
            "Ongoing condition / follow-up",
            "Routine / preventive checkup"
    };

    static final Priority[] CONDITION_PRIORITY = {
            Priority.HIGH, Priority.AVERAGE, Priority.LOW
    };

    /** Reasons a patient can choose when cancelling a booking (Appendix A, Table A1). */
    static final String[] CANCEL_REASONS = {
            "Schedule conflict",
            "Feeling better or no longer needed",
            "Booked by mistake",
            "Found another doctor or clinic",
            "Emergency or personal matter",
            "Other"
    };

    static final LocalTime OPEN_TIME = LocalTime.of(9, 0);
    static final LocalTime CLOSE_TIME = LocalTime.of(17, 0);
    static final int SLOT_MINUTES = 30;

    // ------------------------------------------------------------------
    // Model classes
    // ------------------------------------------------------------------

    static class Appointment {
        static int counter = 1000;

        final int id;
        int queueNumber;
        String fullName;
        String contact;
        String service;
        String doctor;
        LocalTime timeSlot;
        LocalDate date;
        ConsultMode mode;
        Priority priority;
        String meetingLink = "";
        String declineReason = "";
        String cancelReason = "";   // set when the patient cancels the booking
        Status status;

        Appointment(String fullName, String contact, String service,
                    String doctor, LocalTime timeSlot, LocalDate date,
                    ConsultMode mode, Priority priority) {
            this.id = counter++;
            this.fullName = fullName;
            this.contact = contact;
            this.service = service;
            this.doctor = doctor;
            this.timeSlot = timeSlot;
            this.date = date;
            this.mode = mode;
            this.priority = priority;
            this.status = Status.PENDING;
        }

        String getFullName() {
            return fullName;
        }
    }

    /** A doctor + date + time combination (used for alternative suggestions). */
    static class Slot {
        final String doctor;
        final LocalDate date;
        final LocalTime time;

        Slot(String doctor, LocalDate date, LocalTime time) {
            this.doctor = doctor;
            this.date = date;
            this.time = time;
        }
    }

    /** Where a booking was when the patient cancelled it, so undo can put it back there. */
    enum CancelSource { PENDING, QUEUE }

    /** One entry on the undo / redo stacks: the cancelled booking and the list it came from. */
    private static class CancelEntry {
        final Appointment appt;
        final CancelSource source;

        CancelEntry(Appointment appt, CancelSource source) {
            this.appt = appt;
            this.source = source;
        }
    }

    private static class Notif {
        String title;
        String time;
        String message;

        Notif(String title, String time, String message) {
            this.title = title;
            this.time = time;
            this.message = message;
        }
    }

    // ------------------------------------------------------------------
    // State
    // ------------------------------------------------------------------

    private final LinkedList<Appointment> queue = new LinkedList<>();
    private final List<Appointment> pending = new ArrayList<>();      // awaiting doctor decision
    private final List<Appointment> pendingView = new ArrayList<>();  // rows shown in doctor portal
    private final List<Appointment> records = new ArrayList<>();
    private Appointment nowServing = null;

    // Patient cancellations: LIFO stacks, so the most recent cancellation is undone first.
    private final Deque<CancelEntry> undoStack = new ArrayDeque<>();
    private final Deque<CancelEntry> redoStack = new ArrayDeque<>();
    private JButton undoCancelBtn;
    private JButton redoCancelBtn;

    private final Map<String, DocStatus> doctorStatus = new LinkedHashMap<>();

    {
        for (String d : DOCTORS) {
            doctorStatus.put(d, DocStatus.AVAILABLE);
        }
    }

    private final DateTimeFormatter timeFmt = DateTimeFormatter.ofPattern("h:mm a");
    private final DateTimeFormatter dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy");

    private String pendingFullName = "";
    private String pendingContact = "";
    private String pendingAddress = "";
    private String pendingEmail = "";

    private DefaultTableModel queueTableModel;
    private DefaultTableModel recordsTableModel;
    private DefaultTableModel pendingTableModel;

    private JLabel nowServingLabelQueue;
    private JLabel nowServingLabelCheck;
    private JLabel queueCountLabelQueue;
    private JLabel queueCountLabelCheck;

    private JComboBox<String> serviceCombo;
    private JComboBox<String> doctorCombo;
    private JComboBox<ConsultMode> modeCombo;
    private JComboBox<String> conditionCombo;
    private JComboBox<LocalTime> slotCombo;
    private JComboBox<String> askDoctorCombo;
    private JComboBox<String> portalDoctorCombo;
    private JComboBox<DocStatus> portalStatusCombo;
    private JLabel doctorAvailLabel;
    private JLabel priorityHintLabel;
    private Runnable reportUpdater;

    private JLabel confirmDetailsLabel;

    // "Fill Up Info" form fields (kept as fields so they can be cleared for the next client)
    private JTextField fullNameField;
    private JTextField contactField;
    private JTextField addressField;
    private JTextField emailField;
    private JPasswordField passwordField;
    private JLabel statCompletedLabel;
    private JLabel statCancelledLabel;
    private JLabel statDeclinedLabel;
    private JLabel statWaitingLabel;
    private JLabel statPendingLabel;
    private JLabel statTotalLabel;

    private JPanel checkCardsPanel;
    private JPanel askDoctorChatPanel;

    private YearMonth viewMonth = YearMonth.now();
    private LocalDate selectedDate = LocalDate.now();
    private JLabel monthLabel;
    private JPanel calendarGridPanel;

    private final DefaultListModel<Notif> notifModel = new DefaultListModel<>();

    private static final String CARD_SPLASH = "SPLASH";
    private static final String CARD_LOGIN = "LOGIN";
    private static final String CARD_SET = "SET";
    private static final String CARD_CONFIRM = "CONFIRM";
    private static final String CARD_MAIN = "MAIN";
    private static final String CARD_CHECK = "CHECK";
    private static final String CARD_QUEUE = "QUEUE";
    private static final String CARD_RECORDS = "RECORDS";
    private static final String CARD_NOTIF = "NOTIF";
    private static final String CARD_ASKDOC = "ASKDOC";
    private static final String CARD_DOCTOR = "DOCTOR";

    private static final Color BRAND_BLUE = new Color(60, 140, 210);
    private static final Color BANNER_BLUE = new Color(25, 55, 95);
    private static final Color CARD_GRAY = new Color(230, 230, 230);
    private static final Color BUBBLE_DARK = new Color(35, 35, 40);

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel cardPanel = new JPanel(cardLayout);

    private static final String ASSETS_DIR = "assets";

    public UNextApp() {
        super("UNext - Clinic Check-up Appointment & Queue System");

        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1000, 680);
        setLocationRelativeTo(null);
        setMinimumSize(new Dimension(850, 600));

        ImageIcon windowIcon = loadIcon("UN.jpeg", 64);
        if (windowIcon != null) {
            setIconImage(windowIcon.getImage());
        }

        initTableModels();

        cardPanel.add(buildSplashPage(), CARD_SPLASH);
        cardPanel.add(buildLoginPage(), CARD_LOGIN);
        cardPanel.add(buildSetPage(), CARD_SET);
        cardPanel.add(buildConfirmPage(), CARD_CONFIRM);
        cardPanel.add(buildMainPage(), CARD_MAIN);
        cardPanel.add(buildCheckPage(), CARD_CHECK);
        cardPanel.add(buildQueuePage(), CARD_QUEUE);
        cardPanel.add(buildRecordsPage(), CARD_RECORDS);
        cardPanel.add(buildNotifPage(), CARD_NOTIF);
        cardPanel.add(buildAskDoctorPage(), CARD_ASKDOC);
        cardPanel.add(buildDoctorPage(), CARD_DOCTOR);

        add(cardPanel);

        refreshAll();

        cardLayout.show(cardPanel, CARD_SPLASH);
    }

    private void goTo(String card) {
        cardLayout.show(cardPanel, card);
    }

    private void initTableModels() {
        String[] queueCols = {
                "Queue #", "Full Name", "Contact", "Service",
                "Doctor", "Mode", "Priority", "Date", "Time Slot", "Status"
        };

        queueTableModel = new DefaultTableModel(queueCols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };

        String[] recordCols = {
                "Ticket", "Full Name", "Contact", "Service",
                "Doctor", "Mode", "Priority", "Date", "Time Slot", "Final Status"
        };

        recordsTableModel = new DefaultTableModel(recordCols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };

        String[] pendingCols = {
                "Request ID", "Patient", "Contact", "Service",
                "Mode", "Priority", "Date", "Time Slot"
        };

        pendingTableModel = new DefaultTableModel(pendingCols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ImageIcon loadIcon(String fileName, int size) {
        try {
            java.io.File file = new java.io.File(ASSETS_DIR, fileName);
            if (!file.exists()) {
                return null;
            }
            ImageIcon raw = new ImageIcon(file.getPath());
            Image scaled = raw.getImage().getScaledInstance(size, size, Image.SCALE_SMOOTH);
            return new ImageIcon(scaled);
        } catch (Exception ex) {
            return null;
        }
    }

    private JLabel makeLogo(int size) {
        ImageIcon icon = loadIcon("LOGO.jpeg", size);

        if (icon != null) {
            return new JLabel(icon);
        }

        JLabel logo = new JLabel("UN");
        logo.setFont(logo.getFont().deriveFont(Font.BOLD, (float) size / 2));
        logo.setForeground(BRAND_BLUE);
        return logo;
    }

    private JPanel buildHeader(String title, JButton rightAction) {
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(new EmptyBorder(10, 15, 10, 15));

        header.add(makeLogo(40), BorderLayout.WEST);

        if (title != null) {
            JLabel titleLabel = new JLabel(title, SwingConstants.CENTER);
            titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 16f));
            header.add(titleLabel, BorderLayout.CENTER);
        }

        if (rightAction != null) {
            header.add(rightAction, BorderLayout.EAST);
        }

        return header;
    }

    private JButton buildBackToHomeButton() {
        JButton back = new JButton("Back to Home");
        back.addActionListener(e -> goTo(CARD_MAIN));
        return back;
    }

    private JPanel footerWithBackHome(JComponent... extraButtons) {
        JPanel south = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 8));
        for (JComponent c : extraButtons) {
            south.add(c);
        }
        south.add(buildBackToHomeButton());
        return south;
    }

    private JButton makeIconNavButton(String iconFile, String emojiFallback, String label) {
        ImageIcon icon = iconFile == null ? null : loadIcon(iconFile, 40);

        JButton b;

        if (icon != null) {
            b = new JButton("<html><div style='text-align:center;'>" + label + "</div></html>", icon);
            b.setVerticalTextPosition(SwingConstants.BOTTOM);
            b.setHorizontalTextPosition(SwingConstants.CENTER);
        } else {
            b = new JButton(
                    "<html><div style='text-align:center;'>"
                            + "<span style='font-size:30px;'>" + emojiFallback + "</span><br/>"
                            + label + "</div></html>"
            );
        }

        b.setPreferredSize(new Dimension(150, 120));
        b.setFocusPainted(false);
        return b;
    }

    private void addNotification(String message) {
        notifModel.add(0, new Notif("UNext", "just now", message));
    }

    private String ticket(Appointment a) {
        return a.queueNumber > 0 && (a.status == Status.WAITING || a.status == Status.SERVING)
                ? "#" + a.queueNumber
                : "REQ-" + a.id;
    }

    private String priorityHtml(Priority p) {
        String color = p == Priority.HIGH ? "#c0392b"
                : p == Priority.AVERAGE ? "#d68910"
                : "#1e8449";
        return "<b style='color:" + color + ";'>" + p + "</b>";
    }

    private String describeSlot(Slot s) {
        return s.doctor + " | " + s.date.format(dateFmt) + " " + s.time.format(timeFmt);
    }

    private JPanel makeChatBubble(String avatarEmoji, String title, String time, String message) {
        JPanel bubble = new JPanel(new BorderLayout(10, 4)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(BUBBLE_DARK);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        bubble.setOpaque(false);
        bubble.setBorder(new EmptyBorder(10, 12, 10, 12));

        JLabel avatar = new JLabel(avatarEmoji);
        avatar.setFont(avatar.getFont().deriveFont(22f));
        bubble.add(avatar, BorderLayout.WEST);

        JLabel header = new JLabel("<html><b style='color:white;'>" + title
                + "</b> <span style='color:#bbbbbb;font-size:10px;'>" + time + "</span></html>");

        JLabel body = new JLabel("<html><div style='width:380px;color:white;'>" + message + "</div></html>");

        JPanel textStack = new JPanel();
        textStack.setOpaque(false);
        textStack.setLayout(new BoxLayout(textStack, BoxLayout.Y_AXIS));
        textStack.add(header);
        textStack.add(body);

        bubble.add(textStack, BorderLayout.CENTER);
        bubble.setAlignmentX(Component.LEFT_ALIGNMENT);
        bubble.setMaximumSize(new Dimension(520, 130));

        return bubble;
    }

    // ------------------------------------------------------------------
    // Slot availability / conflict detection
    // ------------------------------------------------------------------

    /** A slot is occupied when the SAME doctor already has an active appointment at that date and time. */
    private boolean isSlotTaken(String doctor, LocalDate date, LocalTime slot) {
        for (Appointment a : pending) {
            if (a.doctor.equals(doctor) && a.date.equals(date) && a.timeSlot.equals(slot)) {
                return true;
            }
        }

        for (Appointment a : queue) {
            if (a.doctor.equals(doctor) && a.date.equals(date) && a.timeSlot.equals(slot)) {
                return true;
            }
        }

        return nowServing != null
                && nowServing.doctor.equals(doctor)
                && nowServing.date.equals(date)
                && nowServing.timeSlot.equals(slot);
    }

    private boolean isBookable(String doctor, LocalDate day, LocalTime t) {
        if (doctorStatus.get(doctor) == DocStatus.OFFLINE) {
            return false;
        }
        LocalDate today = LocalDate.now();
        if (day.isBefore(today)) {
            return false;
        }
        if (day.equals(today) && !t.isAfter(LocalTime.now())) {
            return false;
        }
        return !isSlotTaken(doctor, day, t);
    }

    /**
     * Suggest up to 2 later free slots with the same doctor (same day first, then the
     * next 7 days) plus 1 other doctor who is free at the originally requested time.
     */
    private List<Slot> suggestAlternatives(String doctor, LocalDate date, LocalTime requested) {
        List<Slot> out = new ArrayList<>();
        LocalTime after = requested == null ? LocalTime.MIN : requested;

        for (int offset = 0; offset <= 7 && out.size() < 2; offset++) {
            LocalDate day = date.plusDays(offset);
            LocalTime t = OPEN_TIME;

            while (t.isBefore(CLOSE_TIME) && out.size() < 2) {
                boolean later = offset > 0 || t.isAfter(after);
                if (later && isBookable(doctor, day, t)) {
                    out.add(new Slot(doctor, day, t));
                }
                t = t.plusMinutes(SLOT_MINUTES);
            }
        }

        if (requested != null) {
            for (String other : DOCTORS) {
                if (!other.equals(doctor) && isBookable(other, date, requested)) {
                    out.add(new Slot(other, date, requested));
                    break;
                }
            }
        }

        return out;
    }

    private void populateAvailableSlots() {
        if (slotCombo == null || doctorCombo == null) {
            return;
        }

        String doctor = (String) doctorCombo.getSelectedItem();

        slotCombo.removeAllItems();

        LocalTime t = OPEN_TIME;

        while (t.isBefore(CLOSE_TIME)) {
            if (isBookable(doctor, selectedDate, t)) {
                slotCombo.addItem(t);
            }
            t = t.plusMinutes(SLOT_MINUTES);
        }

        if (doctorAvailLabel != null && doctor != null) {
            if (doctorStatus.get(doctor) == DocStatus.OFFLINE) {
                doctorAvailLabel.setText("<html><b style='color:#c0392b;'>Doctor is OFFLINE - not accepting bookings.</b></html>");
            } else {
                doctorAvailLabel.setText("<html><b style='color:#1e8449;'>Doctor is available.</b></html>");
            }
        }
    }

    // ------------------------------------------------------------------
    // Pages
    // ------------------------------------------------------------------

    private JPanel buildSplashPage() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(Color.WHITE);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));

        JLabel logo = makeLogo(180);
        logo.setAlignmentX(Component.CENTER_ALIGNMENT);

        JButton startBtn = new JButton("START");
        startBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
        startBtn.setFont(startBtn.getFont().deriveFont(Font.BOLD));

        center.add(logo);
        center.add(Box.createVerticalStrut(30));
        center.add(startBtn);

        panel.add(center);

        startBtn.addActionListener(e -> goTo(CARD_LOGIN));

        return panel;
    }

    private JPanel buildLoginPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 0, 20, 0));

        panel.add(buildHeader("Fill Up Info", null), BorderLayout.NORTH);

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(new EmptyBorder(20, 60, 20, 60));

        fullNameField = new JTextField();
        contactField = new JTextField();
        addressField = new JTextField();
        emailField = new JTextField();
        passwordField = new JPasswordField();

        form.add(labeledField("Full Name", fullNameField));
        form.add(Box.createVerticalStrut(18));
        form.add(labeledField("Contact Number", contactField));
        form.add(Box.createVerticalStrut(18));
        form.add(labeledField("Address", addressField));
        form.add(Box.createVerticalStrut(18));
        form.add(labeledField("Email", emailField));
        form.add(Box.createVerticalStrut(18));
        form.add(labeledField("Password", passwordField));
        form.add(Box.createVerticalStrut(20));

        JButton submitBtn = new JButton("Submit");
        submitBtn.setFont(submitBtn.getFont().deriveFont(Font.BOLD));

        JPanel submitRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        submitRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        submitRow.add(submitBtn);
        form.add(submitRow);

        JScrollPane scroll = new JScrollPane(form);
        scroll.setBorder(null);
        panel.add(scroll, BorderLayout.CENTER);

        panel.add(footerWithBackHome(), BorderLayout.SOUTH);

        submitBtn.addActionListener(e -> {
            String fullName = fullNameField.getText().trim();
            String contact = contactField.getText().trim();
            String address = addressField.getText().trim();
            String email = emailField.getText().trim();
            char[] password = passwordField.getPassword();

            if (fullName.isEmpty() || contact.isEmpty() || address.isEmpty() || email.isEmpty()) {
                JOptionPane.showMessageDialog(
                        this,
                        "Please fill up all fields.",
                        "Missing Information",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }

            if (!contact.matches("\\d{11}")) {
                JOptionPane.showMessageDialog(
                        this,
                        "Contact number must contain exactly 11 digits.",
                        "Invalid Contact Number",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }

            if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
                JOptionPane.showMessageDialog(
                        this,
                        "Please enter a valid email address.",
                        "Invalid Email",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }

            if (password.length == 0) {
                JOptionPane.showMessageDialog(
                        this,
                        "Please enter a password.",
                        "Missing Information",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }

            pendingFullName = fullName;
            pendingContact = contact;
            pendingAddress = address;
            pendingEmail = email;

            passwordField.setText("");

            goTo(CARD_SET);
        });

        return panel;
    }

    private JPanel labeledField(String label, JTextField field) {
        JPanel wrap = new JPanel(new BorderLayout(0, 6));
        wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
        wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));

        JLabel l = new JLabel(label);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 13f));

        field.setPreferredSize(new Dimension(100, 32));

        wrap.add(l, BorderLayout.NORTH);
        wrap.add(field, BorderLayout.CENTER);
        return wrap;
    }

    private JPanel buildSetPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Set Your Appointment", null), BorderLayout.NORTH);

        JPanel content = new JPanel(new GridLayout(1, 2, 20, 0));
        content.setBorder(new EmptyBorder(10, 20, 10, 20));

        content.add(buildCalendarPanel());

        JScrollPane formScroll = new JScrollPane(buildScheduleFormPanel());
        formScroll.setBorder(null);
        formScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        formScroll.getVerticalScrollBar().setUnitIncrement(16);
        content.add(formScroll);

        panel.add(content, BorderLayout.CENTER);
        panel.add(footerWithBackHome(), BorderLayout.SOUTH);

        return panel;
    }

    private JPanel buildCalendarPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new LineBorder(CARD_GRAY, 1, true));

        JPanel navRow = new JPanel(new BorderLayout());
        navRow.setBorder(new EmptyBorder(10, 10, 0, 10));

        JButton prevBtn = new JButton("<");
        JButton nextBtn = new JButton(">");
        monthLabel = new JLabel("", SwingConstants.CENTER);
        monthLabel.setFont(monthLabel.getFont().deriveFont(Font.BOLD, 15f));

        navRow.add(prevBtn, BorderLayout.WEST);
        navRow.add(monthLabel, BorderLayout.CENTER);
        navRow.add(nextBtn, BorderLayout.EAST);

        panel.add(navRow, BorderLayout.NORTH);

        calendarGridPanel = new JPanel(new GridLayout(0, 7, 4, 4));
        calendarGridPanel.setBorder(new EmptyBorder(10, 10, 10, 10));
        panel.add(calendarGridPanel, BorderLayout.CENTER);

        prevBtn.addActionListener(e -> {
            viewMonth = viewMonth.minusMonths(1);
            refreshCalendarGrid();
        });

        nextBtn.addActionListener(e -> {
            viewMonth = viewMonth.plusMonths(1);
            refreshCalendarGrid();
        });

        refreshCalendarGrid();

        return panel;
    }

    private void refreshCalendarGrid() {
        calendarGridPanel.removeAll();

        monthLabel.setText(viewMonth.getMonth().toString().substring(0, 1)
                + viewMonth.getMonth().toString().substring(1).toLowerCase()
                + " " + viewMonth.getYear());

        String[] dayHeaders = {"Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"};
        for (String d : dayHeaders) {
            JLabel dl = new JLabel(d, SwingConstants.CENTER);
            dl.setFont(dl.getFont().deriveFont(Font.BOLD, 11f));
            calendarGridPanel.add(dl);
        }

        LocalDate firstOfMonth = viewMonth.atDay(1);
        int leadingBlanks = firstOfMonth.getDayOfWeek().getValue() % 7;

        for (int i = 0; i < leadingBlanks; i++) {
            calendarGridPanel.add(new JLabel(""));
        }

        int daysInMonth = viewMonth.lengthOfMonth();

        for (int day = 1; day <= daysInMonth; day++) {
            LocalDate date = viewMonth.atDay(day);

            JButton dayBtn = new JButton(String.valueOf(day));
            dayBtn.setMargin(new Insets(2, 2, 2, 2));
            dayBtn.setFocusPainted(false);

            if (date.isBefore(LocalDate.now())) {
                dayBtn.setEnabled(false);
            }

            if (date.equals(selectedDate)) {
                dayBtn.setBackground(BRAND_BLUE);
                dayBtn.setForeground(Color.WHITE);
                dayBtn.setOpaque(true);
                dayBtn.setBorderPainted(false);
            }

            dayBtn.addActionListener(e -> {
                selectedDate = date;
                refreshCalendarGrid();
                populateAvailableSlots();
            });

            calendarGridPanel.add(dayBtn);
        }

        calendarGridPanel.revalidate();
        calendarGridPanel.repaint();
    }

    /** Panel that always matches the scroll pane's width, so nothing gets cut off sideways. */
    private static class WidthTrackingPanel extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;

        WidthTrackingPanel(LayoutManager lm) {
            super(lm);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
            return 64;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private JPanel buildScheduleFormPanel() {
        JPanel panel = new WidthTrackingPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 8, 3, 8);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1.0;
        c.gridx = 0;

        serviceCombo = new JComboBox<>(SERVICES);
        doctorCombo = new JComboBox<>(DOCTORS);
        modeCombo = new JComboBox<>(ConsultMode.values());
        conditionCombo = new JComboBox<>(CONDITIONS);
        conditionCombo.setSelectedIndex(1);
        slotCombo = new JComboBox<>();

        doctorAvailLabel = new JLabel(" ");
        priorityHintLabel = new JLabel(" ");

        slotCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {

                Object display = value instanceof LocalTime
                        ? ((LocalTime) value).format(timeFmt)
                        : value;

                return super.getListCellRendererComponent(
                        list, display, index, isSelected, cellHasFocus);
            }
        });

        int row = 0;

        c.gridy = row++;
        panel.add(new JLabel("Select Service:"), c);
        c.gridy = row++;
        panel.add(serviceCombo, c);

        c.gridy = row++;
        panel.add(new JLabel("Select Doctor:"), c);
        c.gridy = row++;
        panel.add(doctorCombo, c);
        c.gridy = row++;
        panel.add(doctorAvailLabel, c);

        c.gridy = row++;
        panel.add(new JLabel("Consultation Type:"), c);
        c.gridy = row++;
        panel.add(modeCombo, c);

        c.gridy = row++;
        panel.add(new JLabel("Checkup Status / Urgency:"), c);
        c.gridy = row++;
        panel.add(conditionCombo, c);
        c.gridy = row++;
        panel.add(priorityHintLabel, c);

        c.gridy = row++;
        panel.add(new JLabel("Available Time Slot:"), c);
        c.gridy = row++;
        panel.add(slotCombo, c);

        c.gridy = row++;
        c.insets = new Insets(16, 8, 4, 8);
        JButton bookBtn = new JButton("Request Appointment");
        bookBtn.setFont(bookBtn.getFont().deriveFont(Font.BOLD));
        panel.add(bookBtn, c);

        JTextArea note = new JTextArea(
                "Each doctor can only have one appointment per date and time slot. "
                        + "If your slot is occupied, we will suggest another one. "
                        + "The doctor must accept your request before you are added to the queue."
        );
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setEditable(false);
        note.setFocusable(false);
        note.setOpaque(false);
        note.setFont(note.getFont().deriveFont(Font.ITALIC, 12f));
        note.setColumns(1);   // width is driven by the panel, text wraps to fit
        c.gridy = row++;
        c.insets = new Insets(4, 8, 8, 8);
        panel.add(note, c);

        Runnable updatePriorityHint = () -> {
            Priority p = CONDITION_PRIORITY[conditionCombo.getSelectedIndex()];
            priorityHintLabel.setText("<html>Assigned priority: " + priorityHtml(p) + "</html>");
        };
        conditionCombo.addActionListener(e -> updatePriorityHint.run());
        updatePriorityHint.run();

        doctorCombo.addActionListener(e -> populateAvailableSlots());

        bookBtn.addActionListener(e -> {

            if (pendingFullName.isEmpty() || pendingContact.isEmpty()) {
                JOptionPane.showMessageDialog(
                        this,
                        "Please fill up your info first.",
                        "Missing Information",
                        JOptionPane.WARNING_MESSAGE
                );
                goTo(CARD_LOGIN);
                return;
            }

            String service = (String) serviceCombo.getSelectedItem();
            String doctor = (String) doctorCombo.getSelectedItem();
            ConsultMode mode = (ConsultMode) modeCombo.getSelectedItem();
            Priority priority = CONDITION_PRIORITY[conditionCombo.getSelectedIndex()];
            LocalTime slot = (LocalTime) slotCombo.getSelectedItem();
            LocalDate date = selectedDate;

            if (doctorStatus.get(doctor) == DocStatus.OFFLINE) {
                JOptionPane.showMessageDialog(
                        this,
                        doctor + " is currently OFFLINE and cannot accept new bookings.\n"
                                + "Please choose another doctor.",
                        "Doctor Offline",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }

            // Occupied / fully booked -> suggest another slot
            if (slot == null || isSlotTaken(doctor, date, slot)) {
                Slot alt = askForAlternative(doctor, date, slot);

                if (alt == null) {
                    populateAvailableSlots();
                    return;
                }

                doctor = alt.doctor;
                date = alt.date;
                slot = alt.time;

                selectedDate = date;
                viewMonth = YearMonth.from(date);
                doctorCombo.setSelectedItem(doctor);
                refreshCalendarGrid();
                populateAvailableSlots();
            }

            createBooking(service, doctor, mode, priority, date, slot);
        });

        populateAvailableSlots();

        return panel;
    }

    /** Shows the alternatives dialog. Returns the chosen slot, or null if the patient cancels. */
    private Slot askForAlternative(String doctor, LocalDate date, LocalTime slot) {
        List<Slot> alts = suggestAlternatives(doctor, date, slot);

        String reason = slot == null
                ? doctor + " has no free slots on " + date.format(dateFmt) + "."
                : "The " + slot.format(timeFmt) + " slot with " + doctor + " on "
                + date.format(dateFmt) + " is already occupied.";

        if (alts.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    reason + "\n\nNo alternative slots were found in the next 7 days.",
                    "Slot Occupied",
                    JOptionPane.WARNING_MESSAGE
            );
            return null;
        }

        Object[] options = new Object[alts.size() + 1];
        for (int i = 0; i < alts.size(); i++) {
            options[i] = describeSlot(alts.get(i));
        }
        options[alts.size()] = "Cancel";

        int choice = JOptionPane.showOptionDialog(
                this,
                reason + "\n\nWould you like to book one of these instead?",
                "Slot Occupied - Suggested Alternatives",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[0]
        );

        if (choice < 0 || choice >= alts.size()) {
            return null;
        }

        return alts.get(choice);
    }

    private void createBooking(String service, String doctor, ConsultMode mode,
                               Priority priority, LocalDate date, LocalTime slot) {

        Appointment appt = new Appointment(
                pendingFullName,
                pendingContact,
                service,
                doctor,
                slot,
                date,
                mode,
                priority
        );

        pending.add(appt);

        addNotification("Request REQ-" + appt.id + " sent to " + doctor + " for "
                + date.format(dateFmt) + " " + slot.format(timeFmt)
                + " (" + mode + ", " + priority + " priority). Waiting for the doctor to accept.");

        confirmDetailsLabel.setText(
                "<html><div style='text-align:center;'>"
                        + "<span style='font-size:16px;'><b>Request sent to the doctor!</b></span><br/><br/>"
                        + "Request ID: <b>REQ-" + appt.id + "</b><br/>"
                        + "Status: <b>Waiting for doctor's confirmation</b><br/><br/>"
                        + "Patient: " + appt.getFullName() + "<br/>"
                        + "Service: " + appt.service + "<br/>"
                        + "Doctor: " + appt.doctor + "<br/>"
                        + "Consultation: " + appt.mode + "<br/>"
                        + "Priority: " + priorityHtml(appt.priority) + "<br/>"
                        + "Date: " + appt.date.format(dateFmt) + "<br/>"
                        + "Time Slot: " + slot.format(timeFmt) + "<br/><br/>"
                        + "You will get a queue number once the doctor accepts.<br/>"
                        + "Check the Notifications page for updates."
                        + "</div></html>"
        );

        populateAvailableSlots();
        refreshAll();

        clearClientInfo(); // so the next client starts with a blank form

        goTo(CARD_CONFIRM);
    }

    /** Removes the previous client's info from the form and from memory. */
    private void clearClientInfo() {
        pendingFullName = "";
        pendingContact = "";
        pendingAddress = "";
        pendingEmail = "";

        fullNameField.setText("");
        contactField.setText("");
        addressField.setText("");
        emailField.setText("");
        passwordField.setText("");

        // reset the booking form to its defaults too
        serviceCombo.setSelectedIndex(0);
        doctorCombo.setSelectedIndex(0);
        modeCombo.setSelectedIndex(0);
        conditionCombo.setSelectedIndex(1);
        selectedDate = LocalDate.now();
        viewMonth = YearMonth.now();
        refreshCalendarGrid();
        populateAvailableSlots();
    }

    private JPanel buildConfirmPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 0, 20, 0));

        panel.add(buildHeader("Booking Request", null), BorderLayout.NORTH);

        JPanel centerStack = new JPanel();
        centerStack.setLayout(new BoxLayout(centerStack, BoxLayout.Y_AXIS));

        JLabel bigLogo = makeLogo(110);
        bigLogo.setAlignmentX(Component.CENTER_ALIGNMENT);

        confirmDetailsLabel = new JLabel("No appointment booked yet.");
        confirmDetailsLabel.setHorizontalAlignment(SwingConstants.CENTER);
        confirmDetailsLabel.setBorder(new LineBorder(CARD_GRAY, 2, true));
        confirmDetailsLabel.setOpaque(true);
        confirmDetailsLabel.setBackground(new Color(245, 245, 245));
        confirmDetailsLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        confirmDetailsLabel.setPreferredSize(new Dimension(460, 320));
        confirmDetailsLabel.setMaximumSize(new Dimension(460, 320));

        centerStack.add(Box.createVerticalStrut(10));
        centerStack.add(bigLogo);
        centerStack.add(Box.createVerticalStrut(20));
        centerStack.add(confirmDetailsLabel);

        JPanel wrap = new JPanel(new GridBagLayout());
        wrap.add(centerStack);

        panel.add(wrap, BorderLayout.CENTER);
        panel.add(footerWithBackHome(), BorderLayout.SOUTH);

        return panel;
    }

    private JPanel buildMainPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 0, 20, 0));

        JButton bell = new JButton("\uD83D\uDD14");
        bell.setToolTipText("Notifications");
        bell.addActionListener(e -> goTo(CARD_NOTIF));

        panel.add(buildHeader(null, bell), BorderLayout.NORTH);

        JPanel iconRow = new JPanel(new GridLayout(1, 5, 15, 15));
        iconRow.setBorder(new EmptyBorder(40, 30, 40, 30));

        JButton bookBtn = makeIconNavButton("SCHED.jpeg", "\uD83D\uDD52", "Book Appointment");
        JButton checkBtn = makeIconNavButton("VERIFY.jpeg", "\u2705", "Check Status");
        JButton staffBtn = makeIconNavButton("APPOINTMENT.jpeg", "\uD83E\uDE7A", "Manage Queue");
        JButton doctorBtn = makeIconNavButton(null, "\uD83C\uDFE5", "Doctor Portal");
        JButton askDocBtn = makeIconNavButton(null, "\uD83D\uDCAC", "Ask Doctor Availability");

        iconRow.add(bookBtn);
        iconRow.add(checkBtn);
        iconRow.add(staffBtn);
        iconRow.add(doctorBtn);
        iconRow.add(askDocBtn);

        JPanel center = new JPanel(new GridBagLayout());
        center.add(iconRow);

        panel.add(center, BorderLayout.CENTER);

        bookBtn.addActionListener(e -> goTo(CARD_LOGIN));
        checkBtn.addActionListener(e -> goTo(CARD_CHECK));
        staffBtn.addActionListener(e -> goTo(CARD_QUEUE));
        doctorBtn.addActionListener(e -> goTo(CARD_DOCTOR));
        askDocBtn.addActionListener(e -> goTo(CARD_ASKDOC));

        return panel;
    }

    private JPanel buildCheckPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Check Queue", null), BorderLayout.NORTH);

        JPanel banner = new JPanel(new BorderLayout());
        banner.setBackground(BANNER_BLUE);
        banner.setBorder(new EmptyBorder(15, 15, 15, 15));

        nowServingLabelCheck = new JLabel("NOW SERVING: -- none --");
        nowServingLabelCheck.setForeground(Color.WHITE);
        nowServingLabelCheck.setFont(nowServingLabelCheck.getFont().deriveFont(Font.BOLD, 18f));

        queueCountLabelCheck = new JLabel("Waiting: 0", SwingConstants.RIGHT);
        queueCountLabelCheck.setForeground(Color.WHITE);
        queueCountLabelCheck.setFont(queueCountLabelCheck.getFont().deriveFont(Font.PLAIN, 13f));

        banner.add(nowServingLabelCheck, BorderLayout.WEST);
        banner.add(queueCountLabelCheck, BorderLayout.EAST);

        checkCardsPanel = new JPanel(new GridLayout(0, 3, 12, 12));
        checkCardsPanel.setBorder(new EmptyBorder(15, 0, 15, 0));

        JScrollPane scroll = new JScrollPane(checkCardsPanel);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setBorder(null);

        JPanel middle = new JPanel(new BorderLayout(0, 10));
        middle.add(banner, BorderLayout.NORTH);
        middle.add(scroll, BorderLayout.CENTER);

        panel.add(middle, BorderLayout.CENTER);
        undoCancelBtn = new JButton("Undo Cancel");
        redoCancelBtn = new JButton("Redo Cancel");
        undoCancelBtn.setToolTipText("Bring back the most recently cancelled booking");
        redoCancelBtn.setToolTipText("Cancel again the booking you just brought back");
        undoCancelBtn.addActionListener(e -> undoCancel());
        redoCancelBtn.addActionListener(e -> redoCancel());

        panel.add(footerWithBackHome(undoCancelBtn, redoCancelBtn), BorderLayout.SOUTH);

        return panel;
    }

    private JPanel makeQueueCard(Appointment a, boolean serving) {
        JPanel card = new JPanel(new BorderLayout(4, 4));
        card.setBackground(CARD_GRAY);
        card.setBorder(new EmptyBorder(10, 12, 10, 12));

        JLabel top = new JLabel(ticket(a) + (serving ? "  •  SERVING" : ""));
        top.setFont(top.getFont().deriveFont(Font.BOLD, 14f));

        String link = a.mode == ConsultMode.ONLINE && !a.meetingLink.isEmpty()
                ? "<br/>Link: " + a.meetingLink
                : "";

        JLabel details = new JLabel(
                "<html>"
                        + a.getFullName() + "<br/>"
                        + a.service + "<br/>"
                        + a.doctor + "<br/>"
                        + a.mode + " &nbsp;|&nbsp; Priority: " + priorityHtml(a.priority) + "<br/>"
                        + a.date.format(dateFmt) + " &nbsp; " + a.timeSlot.format(timeFmt) + "<br/>"
                        + "Status: " + (serving ? "SERVING" : a.status)
                        + link
                        + "</html>"
        );
        details.setFont(details.getFont().deriveFont(Font.PLAIN, 12f));
        details.setVerticalAlignment(SwingConstants.TOP);

        card.add(top, BorderLayout.NORTH);
        card.add(details, BorderLayout.CENTER);

        // A booking that is already being served can no longer be cancelled by the patient.
        if (!serving) {
            JButton cancelBooking = new JButton("Cancel Booking");
            cancelBooking.addActionListener(e -> cancelBooking(a));
            JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
            south.setOpaque(false);
            south.add(cancelBooking);
            card.add(south, BorderLayout.SOUTH);
        }

        return card;
    }

    // ------------------------------------------------------------------
    // Patient cancellation with reason, undo and redo (Appendix A)
    // ------------------------------------------------------------------

    /**
     * Asks the patient to choose a cancellation reason and optionally add details.
     * "Other" needs typed text. Returns the reason text, or null if the patient backs out.
     */
    private String askCancelReason(String title, String heading) {
        JComboBox<String> reasonBox = new JComboBox<>();
        reasonBox.addItem("-- Select a reason --");
        for (String r : CANCEL_REASONS) {
            reasonBox.addItem(r);
        }

        JTextArea detailsArea = new JTextArea(3, 28);
        detailsArea.setLineWrap(true);
        detailsArea.setWrapStyleWord(true);

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.add(new JLabel("<html>" + heading + "</html>"));
        form.add(Box.createVerticalStrut(10));
        form.add(new JLabel("Reason for cancelling:"));
        form.add(Box.createVerticalStrut(4));
        reasonBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(reasonBox);
        form.add(Box.createVerticalStrut(10));
        form.add(new JLabel("Details (optional, required for \"Other\"):"));
        form.add(Box.createVerticalStrut(4));
        JScrollPane detailsScroll = new JScrollPane(detailsArea);
        detailsScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(detailsScroll);

        while (true) {
            int result = JOptionPane.showConfirmDialog(this, form, title,
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);

            if (result != JOptionPane.OK_OPTION) {
                return null;
            }

            int index = reasonBox.getSelectedIndex();
            String details = detailsArea.getText().trim();

            if (index <= 0) {
                JOptionPane.showMessageDialog(this,
                        "Please choose a reason before continuing.",
                        "Reason Required", JOptionPane.WARNING_MESSAGE);
                continue;
            }

            String reason = CANCEL_REASONS[index - 1];

            if (index == CANCEL_REASONS.length && details.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                        "Please type your reason in the details box when you choose \"Other\".",
                        "Details Required", JOptionPane.WARNING_MESSAGE);
                continue;
            }

            return details.isEmpty() ? reason : reason + " - " + details;
        }
    }

    /** Asks for a typed reason (used by Undo Cancel). Returns null if the patient backs out. */
    private String askTypedReason(String title, String prompt) {
        while (true) {
            String text = JOptionPane.showInputDialog(this, prompt, title, JOptionPane.QUESTION_MESSAGE);

            if (text == null) {
                return null;
            }

            if (!text.trim().isEmpty()) {
                return text.trim();
            }

            JOptionPane.showMessageDialog(this,
                    "Please give a reason before continuing.",
                    "Reason Required", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Patient cancels a pending or accepted booking. Cannot proceed without a reason. */
    private void cancelBooking(Appointment appt) {
        if (appt == nowServing) {
            return; // no Cancel Booking button is shown for the booking being served
        }

        String reason = askCancelReason("Cancel Booking",
                "Cancel booking <b>REQ-" + appt.id + "</b> with " + appt.doctor + " on "
                        + appt.date.format(dateFmt) + " at " + appt.timeSlot.format(timeFmt) + "?");

        if (reason == null) {
            return; // patient backed out, booking unchanged
        }

        CancelSource source;
        if (pending.remove(appt)) {
            source = CancelSource.PENDING;
        } else if (queue.remove(appt)) {
            source = CancelSource.QUEUE;
        } else {
            JOptionPane.showMessageDialog(this,
                    "This booking can no longer be cancelled because its status has changed.",
                    "Cannot Cancel", JOptionPane.INFORMATION_MESSAGE);
            refreshAll();
            return;
        }

        appt.status = Status.CANCELLED;
        appt.cancelReason = reason;
        appt.queueNumber = 0;
        records.add(appt);

        undoStack.push(new CancelEntry(appt, source));
        redoStack.clear();          // a new cancellation ends the redo history

        renumberQueue();
        addNotification("Booking REQ-" + appt.id + " cancelled by patient (reason: " + reason + ").");
        refreshAll();
    }

    /** Brings back the most recently cancelled booking if its exact slot is still free. */
    private void undoCancel() {
        CancelEntry entry = undoStack.peek();

        if (entry == null) {
            JOptionPane.showMessageDialog(this,
                    "There is no cancellation to undo.",
                    "Nothing to Undo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        Appointment appt = entry.appt;

        if (isSlotTaken(appt.doctor, appt.date, appt.timeSlot)) {
            JOptionPane.showMessageDialog(this,
                    "REQ-" + appt.id + " cannot be restored because another booking now has "
                            + appt.doctor + " on " + appt.date.format(dateFmt) + " at "
                            + appt.timeSlot.format(timeFmt) + ".\nThe booking stays cancelled.",
                    "Slot No Longer Available", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String reason = askTypedReason("Undo Cancel",
                "Reason for restoring REQ-" + appt.id + ":");

        if (reason == null) {
            return;
        }

        undoStack.pop();
        redoStack.push(entry);

        records.remove(appt);
        appt.cancelReason = "";

        if (entry.source == CancelSource.PENDING) {
            appt.status = Status.PENDING;
            pending.add(appt);
        } else {
            appt.status = Status.WAITING;
            queue.add(appt);
            sortQueue();
        }

        renumberQueue();
        addNotification("Cancellation of REQ-" + appt.id + " undone by patient (reason: " + reason
                + "). Booking restored to the "
                + (entry.source == CancelSource.PENDING ? "pending requests." : "queue."));
        refreshAll();
    }

    /** Cancels again the booking that was most recently brought back by Undo Cancel. */
    private void redoCancel() {
        CancelEntry entry = redoStack.peek();

        if (entry == null) {
            JOptionPane.showMessageDialog(this,
                    "There is no cancellation to redo.",
                    "Nothing to Redo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        Appointment appt = entry.appt;

        // The doctor or staff may have acted on the restored booking in the meantime.
        if (!pending.contains(appt) && !queue.contains(appt)) {
            redoStack.pop();
            JOptionPane.showMessageDialog(this,
                    "REQ-" + appt.id + " can no longer be cancelled again because its status has changed.",
                    "Cannot Redo", JOptionPane.INFORMATION_MESSAGE);
            refreshAll();
            return;
        }

        String reason = askCancelReason("Redo Cancel",
                "Cancel booking <b>REQ-" + appt.id + "</b> again?");

        if (reason == null) {
            return;
        }

        redoStack.pop();

        if (entry.source == CancelSource.PENDING) {
            pending.remove(appt);
        } else {
            queue.remove(appt);
        }

        appt.status = Status.CANCELLED;
        appt.cancelReason = reason;
        appt.queueNumber = 0;
        records.add(appt);
        undoStack.push(entry);

        renumberQueue();
        addNotification("Booking REQ-" + appt.id + " cancelled again by patient (reason: " + reason + ").");
        refreshAll();
    }

    private void updateUndoRedoButtons() {
        if (undoCancelBtn != null) {
            undoCancelBtn.setEnabled(!undoStack.isEmpty());
        }
        if (redoCancelBtn != null) {
            redoCancelBtn.setEnabled(!redoStack.isEmpty());
        }
    }

    private void refreshCheckCards() {
        if (checkCardsPanel == null) {
            return;
        }

        checkCardsPanel.removeAll();

        if (nowServing != null) {
            checkCardsPanel.add(makeQueueCard(nowServing, true));
        }

        for (Appointment a : queue) {
            checkCardsPanel.add(makeQueueCard(a, false));
        }

        for (Appointment a : pending) {
            checkCardsPanel.add(makeQueueCard(a, false));
        }

        if (nowServing == null && queue.isEmpty() && pending.isEmpty()) {
            checkCardsPanel.add(new JLabel("No one is currently in the queue."));
        }

        checkCardsPanel.revalidate();
        checkCardsPanel.repaint();
        updateUndoRedoButtons();
    }

    private JPanel buildAskDoctorPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Is the Doctor Available?", null), BorderLayout.NORTH);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 10));
        askDoctorCombo = new JComboBox<>(DOCTORS);
        JButton askBtn = new JButton("Ask");

        top.add(new JLabel("Doctor:"));
        top.add(askDoctorCombo);
        top.add(askBtn);

        askDoctorChatPanel = new JPanel();
        askDoctorChatPanel.setLayout(new BoxLayout(askDoctorChatPanel, BoxLayout.Y_AXIS));
        askDoctorChatPanel.setBorder(new EmptyBorder(15, 15, 15, 15));
        askDoctorChatPanel.setBackground(new Color(245, 245, 245));
        askDoctorChatPanel.setOpaque(true);

        JScrollPane scroll = new JScrollPane(askDoctorChatPanel);
        scroll.setBorder(new LineBorder(BRAND_BLUE, 2, true));

        JPanel middle = new JPanel(new BorderLayout(0, 10));
        middle.add(top, BorderLayout.NORTH);
        middle.add(scroll, BorderLayout.CENTER);
        middle.setBorder(new EmptyBorder(10, 40, 10, 40));

        panel.add(middle, BorderLayout.CENTER);
        panel.add(footerWithBackHome(), BorderLayout.SOUTH);

        askBtn.addActionListener(e -> {
            String doctor = (String) askDoctorCombo.getSelectedItem();

            boolean offline = doctorStatus.get(doctor) == DocStatus.OFFLINE;
            boolean busyNow = nowServing != null && doctor.equals(nowServing.doctor);

            long waitingForDoctor = queue.stream()
                    .filter(a -> doctor.equals(a.doctor))
                    .count();

            long pendingForDoctor = pending.stream()
                    .filter(a -> doctor.equals(a.doctor))
                    .count();

            String answer;
            if (offline) {
                answer = doctor + " is currently OFFLINE and not accepting appointments.";
            } else if (busyNow) {
                answer = doctor + " is currently BUSY with a patient right now.";
            } else if (waitingForDoctor > 0 || pendingForDoctor > 0) {
                answer = doctor + " is AVAILABLE, with " + waitingForDoctor
                        + " appointment(s) in queue and " + pendingForDoctor
                        + " request(s) awaiting approval.";
            } else {
                answer = doctor + " is AVAILABLE with no appointments waiting today.";
            }

            JPanel bubble = makeChatBubble("\uD83E\uDE7A", "UNext", "just now", answer);
            bubble.setAlignmentX(Component.LEFT_ALIGNMENT);

            askDoctorChatPanel.add(Box.createVerticalStrut(8));
            askDoctorChatPanel.add(bubble);
            askDoctorChatPanel.revalidate();
            askDoctorChatPanel.repaint();
        });

        return panel;
    }

    // ------------------------------------------------------------------
    // Doctor portal: set availability, accept / decline consultations
    // ------------------------------------------------------------------

    private JPanel buildDoctorPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Doctor Portal", null), BorderLayout.NORTH);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 10));
        portalDoctorCombo = new JComboBox<>(DOCTORS);
        portalStatusCombo = new JComboBox<>(DocStatus.values());
        JButton setStatusBtn = new JButton("Update Availability");

        top.add(new JLabel("Doctor:"));
        top.add(portalDoctorCombo);
        top.add(new JLabel("Availability:"));
        top.add(portalStatusCombo);
        top.add(setStatusBtn);

        JTable table = new JTable(pendingTableModel);
        table.setRowHeight(24);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JLabel caption = new JLabel("Pending consultation requests for the selected doctor:");
        caption.setBorder(new EmptyBorder(0, 0, 4, 0));

        JPanel tableWrap = new JPanel(new BorderLayout(0, 4));
        tableWrap.add(caption, BorderLayout.NORTH);
        tableWrap.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel middle = new JPanel(new BorderLayout(0, 10));
        middle.add(top, BorderLayout.NORTH);
        middle.add(tableWrap, BorderLayout.CENTER);

        panel.add(middle, BorderLayout.CENTER);

        JButton acceptBtn = new JButton("Accept Consultation");
        JButton declineBtn = new JButton("Decline Consultation");

        panel.add(footerWithBackHome(acceptBtn, declineBtn), BorderLayout.SOUTH);

        portalDoctorCombo.addActionListener(e -> {
            String doctor = (String) portalDoctorCombo.getSelectedItem();
            portalStatusCombo.setSelectedItem(doctorStatus.get(doctor));
            refreshPendingTable();
        });

        setStatusBtn.addActionListener(e -> {
            String doctor = (String) portalDoctorCombo.getSelectedItem();
            DocStatus newStatus = (DocStatus) portalStatusCombo.getSelectedItem();
            doctorStatus.put(doctor, newStatus);

            addNotification(doctor + " is now " + newStatus + ".");

            if (newStatus == DocStatus.OFFLINE) {
                long affected = pending.stream().filter(a -> doctor.equals(a.doctor)).count()
                        + queue.stream().filter(a -> doctor.equals(a.doctor)).count();
                if (affected > 0) {
                    JOptionPane.showMessageDialog(this,
                            doctor + " is now OFFLINE.\n" + affected
                                    + " existing request(s)/appointment(s) were not removed. "
                                    + "Please accept, decline or cancel them as needed.",
                            "Availability Updated", JOptionPane.INFORMATION_MESSAGE);
                }
            }

            populateAvailableSlots();
            refreshAll();
        });

        acceptBtn.addActionListener(e -> {
            Appointment a = selectedPending(table);
            if (a == null) {
                return;
            }

            if (doctorStatus.get(a.doctor) == DocStatus.OFFLINE) {
                JOptionPane.showMessageDialog(this,
                        "Set the doctor's availability to Available before accepting consultations.",
                        "Doctor Offline", JOptionPane.WARNING_MESSAGE);
                return;
            }

            pending.remove(a);
            a.status = Status.WAITING;

            if (a.mode == ConsultMode.ONLINE) {
                a.meetingLink = "https://meet.unext.local/room-" + a.id;
            }

            queue.add(a);
            sortQueue();
            renumberQueue();

            String extra = a.mode == ConsultMode.ONLINE
                    ? " Join online at " + a.meetingLink + "."
                    : " Please proceed to the clinic.";

            String queueInfo = a.status == Status.SCHEDULED
                    ? ". Scheduled (stored in queue) - your queue number will be given on "
                    : ". Queue number #" + a.queueNumber + " on ";

            addNotification(a.doctor + " ACCEPTED REQ-" + a.id + " for " + a.getFullName()
                    + queueInfo
                    + a.date.format(dateFmt) + " " + a.timeSlot.format(timeFmt)
                    + " (" + a.mode + ", " + a.priority + " priority)." + extra);

            refreshAll();
        });

        declineBtn.addActionListener(e -> {
            Appointment a = selectedPending(table);
            if (a == null) {
                return;
            }

            String reason = JOptionPane.showInputDialog(this,
                    "Reason for declining REQ-" + a.id + " (optional):",
                    "Decline Consultation", JOptionPane.QUESTION_MESSAGE);

            if (reason == null) {
                return; // doctor pressed Cancel
            }

            pending.remove(a);
            a.status = Status.DECLINED;
            a.declineReason = reason.trim();
            records.add(a);

            // The declined slot is free again, so we can suggest alternatives to the patient
            List<Slot> alts = suggestAlternatives(a.doctor, a.date, a.timeSlot);
            String suggestion = alts.isEmpty()
                    ? " No alternative slot is available right now - please try booking again later."
                    : " Suggested alternative: " + describeSlot(alts.get(0)) + ".";

            addNotification(a.doctor + " DECLINED REQ-" + a.id + " for " + a.getFullName()
                    + (a.declineReason.isEmpty() ? "." : " (reason: " + a.declineReason + ").")
                    + suggestion);

            refreshAll();
        });

        portalStatusCombo.setSelectedItem(doctorStatus.get(DOCTORS[0]));

        return panel;
    }

    private Appointment selectedPending(JTable table) {
        int row = table.getSelectedRow();

        if (row < 0 || row >= pendingView.size()) {
            JOptionPane.showMessageDialog(this,
                    "Select a pending request in the table first.",
                    "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return null;
        }

        return pendingView.get(row);
    }

    private void refreshPendingTable() {
        if (pendingTableModel == null || portalDoctorCombo == null) {
            return;
        }

        String doctor = (String) portalDoctorCombo.getSelectedItem();

        pendingView.clear();
        for (Appointment a : pending) {
            if (a.doctor.equals(doctor)) {
                pendingView.add(a);
            }
        }

        pendingView.sort(Comparator.comparing((Appointment a) -> a.date)
                .thenComparingInt(a -> a.priority.ordinal())
                .thenComparing(a -> a.timeSlot));

        pendingTableModel.setRowCount(0);

        for (Appointment a : pendingView) {
            pendingTableModel.addRow(new Object[]{
                    "REQ-" + a.id,
                    a.getFullName(),
                    a.contact,
                    a.service,
                    a.mode,
                    a.priority,
                    a.date.format(dateFmt),
                    a.timeSlot.format(timeFmt)
            });
        }
    }

    // ------------------------------------------------------------------
    // Staff queue management
    // ------------------------------------------------------------------

    private JPanel buildQueuePage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Manage Queue (Staff)", null), BorderLayout.NORTH);

        JPanel banner = new JPanel(new BorderLayout());
        banner.setBackground(BANNER_BLUE);
        banner.setBorder(new EmptyBorder(15, 15, 15, 15));

        nowServingLabelQueue = new JLabel("NOW SERVING: -- none --");
        nowServingLabelQueue.setForeground(Color.WHITE);
        nowServingLabelQueue.setFont(nowServingLabelQueue.getFont().deriveFont(Font.BOLD, 22f));

        queueCountLabelQueue = new JLabel("Waiting: 0", SwingConstants.RIGHT);
        queueCountLabelQueue.setForeground(Color.WHITE);
        queueCountLabelQueue.setFont(queueCountLabelQueue.getFont().deriveFont(Font.PLAIN, 15f));

        banner.add(nowServingLabelQueue, BorderLayout.WEST);
        banner.add(queueCountLabelQueue, BorderLayout.EAST);

        JTable table = new JTable(queueTableModel);
        table.setRowHeight(24);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JPanel middle = new JPanel(new BorderLayout(0, 10));
        middle.add(banner, BorderLayout.NORTH);
        middle.add(new JScrollPane(table), BorderLayout.CENTER);

        panel.add(middle, BorderLayout.CENTER);

        JButton callNextBtn = new JButton("Call Next");
        JButton completeBtn = new JButton("Mark Completed");
        JButton transferBtn = new JButton("Send Back to Queue");
        JButton cancelBtn = new JButton("Cancel");
        JButton reportsBtn = new JButton("View Records & Reports");

        panel.add(footerWithBackHome(callNextBtn, completeBtn, transferBtn, cancelBtn, reportsBtn),
                BorderLayout.SOUTH);

        reportsBtn.addActionListener(e -> goTo(CARD_RECORDS));

        callNextBtn.addActionListener(e -> {
            if (nowServing != null) {
                JOptionPane.showMessageDialog(this,
                        "A customer is already being served. Complete or cancel first.",
                        "Busy", JOptionPane.WARNING_MESSAGE);
                return;
            }
            renumberQueue(); // refresh WAITING / SCHEDULED in case the date changed

            // Only appointments dated TODAY can be called. The queue is ordered
            // date -> priority (High first) -> time, so the first WAITING one is next.
            Appointment next = null;
            for (Appointment a : queue) {
                if (a.status == Status.WAITING) {
                    next = a;
                    break;
                }
            }

            if (next == null) {
                String msg = queue.isEmpty()
                        ? "The queue is empty."
                        : "No appointments are scheduled for today.\n"
                        + queue.size() + " future appointment(s) are stored in the queue "
                        + "and can only be called on their scheduled date.";
                JOptionPane.showMessageDialog(this, msg, "Nothing to Call",
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            queue.remove(next);
            nowServing = next;
            nowServing.status = Status.SERVING;

            addNotification("Now serving #" + nowServing.queueNumber
                    + " (" + nowServing.getFullName() + ", " + nowServing.priority
                    + " priority, " + nowServing.mode + ")");

            renumberQueue();
            refreshAll();
        });

        completeBtn.addActionListener(e -> {
            if (nowServing == null) {
                JOptionPane.showMessageDialog(this,
                        "No customer is currently being served.",
                        "Nothing to Complete", JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            nowServing.status = Status.COMPLETED;
            addNotification("Appointment #" + nowServing.queueNumber + " completed");
            records.add(nowServing);
            nowServing = null;

            refreshAll();
        });

        transferBtn.addActionListener(e -> {
            if (nowServing == null) {
                JOptionPane.showMessageDialog(this,
                        "No customer is currently being served.",
                        "Nothing to Transfer", JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            nowServing.status = Status.WAITING;
            queue.add(nowServing);
            sortQueue();

            addNotification("Appointment for " + nowServing.getFullName() + " sent back to queue");

            nowServing = null;
            renumberQueue();

            refreshAll();
        });

        cancelBtn.addActionListener(e -> {
            int selectedRow = table.getSelectedRow();

            if (selectedRow < 0) {
                JOptionPane.showMessageDialog(this,
                        "Select an appointment in the table to cancel.",
                        "No Selection", JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            Appointment target;

            if (nowServing != null && selectedRow == 0) {
                target = nowServing;
            } else {
                int queueIndex = nowServing != null ? selectedRow - 1 : selectedRow;

                if (queueIndex < 0 || queueIndex >= queue.size()) {
                    JOptionPane.showMessageDialog(this,
                            "Invalid appointment selection.",
                            "Invalid Selection", JOptionPane.WARNING_MESSAGE);
                    return;
                }

                target = queue.get(queueIndex);
            }

            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "Cancel appointment for " + target.getFullName()
                            + "?\n\nCurrent status: " + target.status,
                    "Confirm Cancel",
                    JOptionPane.YES_NO_OPTION
            );

            if (confirm == JOptionPane.YES_OPTION) {
                if (target == nowServing) {
                    nowServing.status = Status.CANCELLED;
                    addNotification("Appointment #" + nowServing.queueNumber + " cancelled");
                    records.add(nowServing);
                    nowServing = null;
                } else {
                    queue.remove(target);
                    target.status = Status.CANCELLED;
                    addNotification("Appointment " + ticket(target) + " cancelled");
                    records.add(target);
                }

                renumberQueue();
                refreshAll();
            }
        });

        return panel;
    }

    private JPanel statBox(String label, JLabel valueLabel) {
        JPanel box = new JPanel(new BorderLayout());
        box.setBackground(CARD_GRAY);
        box.setBorder(new EmptyBorder(10, 10, 10, 10));

        valueLabel.setHorizontalAlignment(SwingConstants.CENTER);
        valueLabel.setFont(valueLabel.getFont().deriveFont(Font.BOLD, 22f));

        JLabel caption = new JLabel(label, SwingConstants.CENTER);
        caption.setFont(caption.getFont().deriveFont(Font.PLAIN, 12f));

        box.add(valueLabel, BorderLayout.CENTER);
        box.add(caption, BorderLayout.SOUTH);

        return box;
    }

    private JPanel buildRecordsPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Records & Reports", null), BorderLayout.NORTH);

        statCompletedLabel = new JLabel("0");
        statCancelledLabel = new JLabel("0");
        statDeclinedLabel = new JLabel("0");
        statWaitingLabel = new JLabel("0");
        statPendingLabel = new JLabel("0");
        statTotalLabel = new JLabel("0");

        JPanel statRow = new JPanel(new GridLayout(1, 6, 12, 0));
        statRow.setBorder(new EmptyBorder(0, 0, 12, 0));
        statRow.add(statBox("Completed", statCompletedLabel));
        statRow.add(statBox("Cancelled", statCancelledLabel));
        statRow.add(statBox("Declined", statDeclinedLabel));
        statRow.add(statBox("Waiting", statWaitingLabel));
        statRow.add(statBox("Pending Approval", statPendingLabel));
        statRow.add(statBox("Total", statTotalLabel));

        JTable table = new JTable(recordsTableModel);
        table.setRowHeight(24);

        JPanel middle = new JPanel(new BorderLayout(0, 10));
        middle.add(statRow, BorderLayout.NORTH);
        middle.add(new JScrollPane(table), BorderLayout.CENTER);

        panel.add(middle, BorderLayout.CENTER);

        JLabel reportLabel = new JLabel();
        reportLabel.setFont(reportLabel.getFont().deriveFont(Font.PLAIN, 14f));

        JButton refreshBtn = new JButton("Refresh Report");

        JPanel south = new JPanel(new BorderLayout());
        south.add(reportLabel, BorderLayout.CENTER);
        south.add(footerWithBackHome(refreshBtn), BorderLayout.EAST);

        panel.add(south, BorderLayout.SOUTH);

        Runnable updateReport = () -> {
            long completed = records.stream().filter(a -> a.status == Status.COMPLETED).count();
            long cancelled = records.stream().filter(a -> a.status == Status.CANCELLED).count();
            long declined = records.stream().filter(a -> a.status == Status.DECLINED).count();
            long waiting = queue.size();
            long pend = pending.size();
            long total = records.size() + queue.size() + pending.size() + (nowServing != null ? 1 : 0);

            reportLabel.setText(String.format(
                    "<html>Today's Summary &nbsp;|&nbsp; "
                            + "Completed: <b>%d</b> &nbsp; "
                            + "Cancelled: <b>%d</b> &nbsp; "
                            + "Declined: <b>%d</b> &nbsp; "
                            + "Waiting: <b>%d</b> &nbsp; "
                            + "Pending: <b>%d</b></html>",
                    completed, cancelled, declined, waiting, pend));

            statCompletedLabel.setText(String.valueOf(completed));
            statCancelledLabel.setText(String.valueOf(cancelled));
            statDeclinedLabel.setText(String.valueOf(declined));
            statWaitingLabel.setText(String.valueOf(waiting));
            statPendingLabel.setText(String.valueOf(pend));
            statTotalLabel.setText(String.valueOf(total));
        };

        refreshBtn.addActionListener(e -> {
            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "This will clear all records and reset the report.\n\nContinue?",
                    "Confirm Refresh Report",
                    JOptionPane.YES_NO_OPTION
            );

            if (confirm != JOptionPane.YES_OPTION) {
                return;
            }

            records.clear();
            refreshRecordsTable();
            updateReport.run();
        });

        updateReport.run();
        this.reportUpdater = updateReport;

        return panel;
    }

    private JPanel buildNotifPage() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(0, 15, 15, 15));

        panel.add(buildHeader("Notifications", null), BorderLayout.NORTH);

        JList<Notif> notifList = new JList<>(notifModel);
        notifList.setEnabled(false);
        notifList.setCellRenderer((list, value, index, isSelected, cellHasFocus) ->
                makeChatBubble("\uD83D\uDD14", value.title, value.time, value.message));
        notifList.setBorder(new EmptyBorder(10, 40, 10, 40));

        JScrollPane scroll = new JScrollPane(notifList);
        panel.add(scroll, BorderLayout.CENTER);

        panel.add(footerWithBackHome(), BorderLayout.SOUTH);

        return panel;
    }

    // ------------------------------------------------------------------
    // Queue ordering / refreshing
    // ------------------------------------------------------------------

    /** Order: earliest date, then priority (High -> Average -> Low), then appointment time. */
    private void sortQueue() {
        queue.sort(Comparator.comparing((Appointment a) -> a.date)
                .thenComparingInt(a -> a.priority.ordinal())
                .thenComparing(a -> a.timeSlot));
    }

    /**
     * Only appointments dated today (or earlier, if left over) are WAITING and get a queue
     * number. Future-dated ones are SCHEDULED: stored in the queue, no number, cannot be called.
     */
    private void renumberQueue() {
        LocalDate today = LocalDate.now();
        int n = nowServing != null ? 1 : 0;

        for (Appointment a : queue) {
            if (a.date.isAfter(today)) {
                a.status = Status.SCHEDULED;
                a.queueNumber = 0;
            } else {
                a.status = Status.WAITING;
                n++;
                a.queueNumber = n;
            }
        }
    }

    private long waitingTodayCount() {
        return queue.stream().filter(a -> a.status == Status.WAITING).count();
    }

    private long scheduledCount() {
        return queue.stream().filter(a -> a.status == Status.SCHEDULED).count();
    }

    private String queueNumText(Appointment a) {
        return a.queueNumber > 0 ? "#" + a.queueNumber : "--";
    }

    private void refreshAll() {
        refreshQueueTable();
        refreshRecordsTable();
        refreshPendingTable();
        populateAvailableSlots();
        refreshCheckCards();
    }

    private void refreshQueueTable() {
        queueTableModel.setRowCount(0);

        if (nowServing != null) {
            queueTableModel.addRow(new Object[]{
                    "#" + nowServing.queueNumber,
                    nowServing.getFullName(),
                    nowServing.contact,
                    nowServing.service,
                    nowServing.doctor,
                    nowServing.mode,
                    nowServing.priority,
                    nowServing.date.format(dateFmt),
                    nowServing.timeSlot.format(timeFmt),
                    "SERVING"
            });
        }

        for (Appointment a : queue) {
            queueTableModel.addRow(new Object[]{
                    queueNumText(a),
                    a.getFullName(),
                    a.contact,
                    a.service,
                    a.doctor,
                    a.mode,
                    a.priority,
                    a.date.format(dateFmt),
                    a.timeSlot.format(timeFmt),
                    a.status
            });
        }

        String nowServingText = nowServing == null
                ? "NOW SERVING: -- none --"
                : "NOW SERVING: #" + nowServing.queueNumber + "  "
                + nowServing.getFullName() + "  (" + nowServing.service + ")";

        String waitingText = "Waiting today: " + waitingTodayCount()
                + "  |  Scheduled (future): " + scheduledCount();

        if (nowServingLabelQueue != null) {
            nowServingLabelQueue.setText(nowServingText);
            queueCountLabelQueue.setText(waitingText);
        }

        if (nowServingLabelCheck != null) {
            nowServingLabelCheck.setText(nowServingText);
            queueCountLabelCheck.setText(waitingText);
        }

        refreshCheckCards();
    }

    private void refreshRecordsTable() {
        recordsTableModel.setRowCount(0);

        for (Appointment a : records) {
            recordsTableModel.addRow(new Object[]{
                    ticket(a),
                    a.getFullName(),
                    a.contact,
                    a.service,
                    a.doctor,
                    a.mode,
                    a.priority,
                    a.date.format(dateFmt),
                    a.timeSlot.format(timeFmt),
                    a.status
            });
        }

        if (reportUpdater != null) {
            reportUpdater.run();
        }
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }

        SwingUtilities.invokeLater(() -> new UNextApp().setVisible(true));
    }
}
