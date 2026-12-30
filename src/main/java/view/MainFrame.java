package view;

import model.Row;
import model.User;
import service.CinemaService;
import java.awt.*;
import java.net.URI;
import java.time.*;
import java.util.*;
import javax.swing.*;
import static view.Ui.*;
import static service.CinemaService.*;

final class MainFrame {
    private static final String[] GENRES = {"Hành động","Phiêu lưu","Hoạt hình","Hài","Tâm lý","Tình cảm","Kinh dị",
        "Khoa học viễn tưởng","Giả tưởng","Hình sự","Bí ẩn","Tài liệu","Gia đình","Âm nhạc","Lịch sử","Chiến tranh"};
    final JFrame frame;
    final CinemaService cinema;
    final User user;
    private final Runnable logout;
    private final dao.AdminDAO adminDao;
    private final JPanel content = panel(new BorderLayout(0,14),BG);
    private final Map<String,JButton> nav = new LinkedHashMap<>();
    private javax.swing.Timer clock;

    MainFrame(JFrame frame, CinemaService cinema, User user, dao.AdminDAO adminDao, Runnable logout) {
        this.frame=frame;
        this.cinema=cinema;
        this.user=user;
        this.logout=logout;
        this.adminDao=adminDao;
    }

    void open() throws Exception {
        JPanel root = panel(new BorderLayout(),BG);
        JPanel side = column(NAV);
        side.setBorder(pad(18));
        side.setPreferredSize(new Dimension(218,0));
        side.add(label("Alpha Cinema",23,WHITE,true));
        String roleName = user.admin() ? "Quản trị rạp" : user.staff() ? "Thu ngân" : "Đặt vé rạp phim";
        side.add(label(roleName,13,new Color(0x9de5cd),false));
        side.add(Box.createVerticalStrut(27));
        addNav(side,"Phim sắp chiếu",() -> moviePage(UPCOMING));
        addNav(side,"Phim đang chiếu",() -> moviePage(NOW));
        addNav(side,"Có thể đặt trước",() -> moviePage(PRESALE));
        AdminPages admin = new AdminPages(this,adminDao);
        side.add(Box.createVerticalStrut(17));
        addNav(side,"Mã giảm giá",admin::discounts);
        if (!user.customer()) {
            addNav(side,"Dịch vụ",admin::products);
            if (user.admin()) addNav(side,"Doanh thu",admin::reports);
            addNav(side,"Khách hàng thân thiết",() -> new LoyaltyPage(this).show());
        }
        if (user.admin()) addNav(side,"Quản lý nhân viên",() -> new EmployeePage(this).show());
        if (user.customer()) {
            addNav(side,"Lịch sử mua hàng",() -> new PurchaseHistoryPage(this).show());
            addNav(side,"Tài khoản",() -> new CustomerPage(this).show());
        }
        else addNav(side,"Tính năng khác",this::settings);
        side.add(Box.createVerticalGlue());
        side.add(Box.createVerticalStrut(6));
        JButton signOut = button("Đăng xuất",false,frame,() -> { clock.stop(); logout.run(); });
        signOut.setAlignmentX(Component.LEFT_ALIGNMENT);
        side.add(signOut);
        root.add(side,BorderLayout.WEST);
        JPanel workspace = panel(new BorderLayout(),BG);
        JPanel top = panel(new BorderLayout(),WHITE);
        top.setBorder(new javax.swing.border.EmptyBorder(13,24,13,24));
        top.add(label(user.name(),15,INK,true),BorderLayout.WEST);
        JLabel time = label(LocalDateTime.now().format(STAMP),14,MUTED,false);
        top.add(time,BorderLayout.EAST);
        workspace.add(top,BorderLayout.NORTH);
        content.setBorder(pad(22));
        workspace.add(content,BorderLayout.CENTER);
        root.add(workspace,BorderLayout.CENTER);
        frame.getRootPane().setDefaultButton(null);
        frame.setContentPane(root);
        clock = new javax.swing.Timer(1000,e -> time.setText(LocalDateTime.now().format(STAMP)));
        clock.start();
        nav.get("Phim đang chiếu").doClick();
    }

    private void addNav(JPanel side, String name, Ui.Action view) {
        JButton b = button(name,false,frame,() -> {
            view.run();
            for (JButton other : nav.values()) other.setBackground(NAV);
            nav.get(name).setBackground(ACCENT);
        });
        b.setBackground(NAV);
        b.setForeground(WHITE);
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setMaximumSize(new Dimension(Integer.MAX_VALUE,42));
        b.setAlignmentX(Component.LEFT_ALIGNMENT);
        side.add(b);
        side.add(Box.createVerticalStrut(4));
        nav.put(name,b);
    }

    void page(String title, JComponent body, JComponent actions) {
        JPanel heading = panel(new BorderLayout(10,0),BG);
        heading.add(label(title,32,INK,true),BorderLayout.WEST);
        if (actions != null) heading.add(actions,BorderLayout.EAST);
        content.removeAll();
        content.add(heading,BorderLayout.NORTH);
        content.add(body,BorderLayout.CENTER);
        frame.revalidate();
        frame.repaint();
    }

    private static String statusName(String status) {
        return switch (status) {
            case NOW -> "Phim đang chiếu";
            case PRESALE -> "Có thể đặt trước";
            default -> "Phim sắp chiếu";
        };
    }

    private void moviePage(String status) throws Exception {
        var movies = cinema.movies(status);
        JPanel controls = row(BG);
        controls.add(button("Làm mới",false,frame,() -> moviePage(status)));
        if (user.admin() && UPCOMING.equals(status)) {
            controls.add(button("Thêm phim",true,frame,this::newMovie));
        }
        BannerCarousel banner = new BannerCarousel(cinema.banners());
        JPanel heading = panel(new BorderLayout(10,0),BG);
        heading.add(label(statusName(status),32,INK,true),BorderLayout.WEST);
        heading.add(controls,BorderLayout.EAST);
        JPanel header = panel(new BorderLayout(0,14),BG);
        if (banner.hasImages()) header.add(banner,BorderLayout.NORTH);
        header.add(heading,BorderLayout.SOUTH);
        JPanel movieContent = new JPanel(new BorderLayout(0,14)) {
            @Override public Dimension getPreferredSize() {
                return new Dimension(0,super.getPreferredSize().height);
            }
        };
        movieContent.setBackground(BG);
        movieContent.add(header,BorderLayout.NORTH);
        movieContent.add(movieGrid(status,movies),BorderLayout.CENTER);
        JScrollPane viewport = scroll(movieContent);
        viewport.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        content.removeAll();
        content.add(viewport,BorderLayout.CENTER);
        frame.revalidate();
        frame.repaint();
    }
    private JComponent movieGrid(String status, java.util.List<Row> movies) {
        JPanel top = panel(new BorderLayout(),BG);
        if (movies.isEmpty()) {
            top.add(label("Chưa có phim trong mục này.",16,MUTED,false), BorderLayout.NORTH);
            return top;
        }
        int columns = 4;
        JPanel grid = panel(new GridLayout(0, columns, 16, 24), BG);
        for (Row movie : movies) {
            grid.add(movieCard(status,movie));
        }
        int emptyCells = (columns - movies.size() % columns) % columns;
        for (int i = 0; i < emptyCells; i++) {
            grid.add(Box.createGlue());
        }
        top.add(grid, BorderLayout.NORTH);
        return top;
    }

    private void manageBanners() throws Exception {
        JPanel root = panel(new BorderLayout(0,10),WHITE);
        JTable images = table("Tên ảnh");
        root.add(scroll(images),BorderLayout.CENTER);
        JPanel actions = row(WHITE);
        root.add(actions,BorderLayout.SOUTH);
        JDialog d = dialog(frame,"Quản lý banner",root,520,345);
        var current = new ArrayList<Row>();
        Ui.Action refresh = () -> {
            current.clear();
            current.addAll(cinema.banners());
            clearTable(images);
            for (Row item : current) tableRow(images,item.s("name"));
        };
        actions.add(button("Thêm ảnh",true,d,() -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setMultiSelectionEnabled(true);
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "Ảnh PNG, JPG, GIF","png","jpg","jpeg","gif"));
            if (chooser.showOpenDialog(d) != JFileChooser.APPROVE_OPTION) return;
            var uploads = new ArrayList<Map.Entry<String,byte[]>>();
            for (java.io.File file : chooser.getSelectedFiles()) {
                uploads.add(Map.entry(file.getName(),readImage(file.toPath())));
            }
            cinema.addBanners(user,uploads);
            refresh.run();
        }));
        actions.add(button("Xóa ảnh",false,d,() -> {
            Row banner = current.get(selected(images));
            if (!confirm(d,"Xóa banner","Xóa ảnh " + banner.s("name") + "?","Xóa ảnh")) return;
            cinema.deleteBanner(user,banner.i("id"));
            refresh.run();
        }));
        refresh.run();
        d.setVisible(true);
    }
    private JPanel movieCard(String status, Row movie) {
        String name = movie.s("title");
        String ageRating = movie.s("rating");
        JLabel poster = picture(movie.image("poster"), 188, 290, "Alpha Cinema");
        JButton cover = new JButton();
        cover.setLayout(new BorderLayout());
        cover.setBorder(pad(0));
        cover.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        cover.setToolTipText(name);
        cover.getAccessibleContext().setAccessibleName("Thông tin phim " + name);
        cover.addActionListener(e -> detail(movie));
        JLabel badge = label(ageRating, 14, WHITE, true);
        badge.setOpaque(true);
        badge.setBorder(new javax.swing.border.EmptyBorder(2, 9, 2, 9));
        badge.setBackground(switch (ageRating) {
            case "P" -> new Color(0x538523);
            case "K" -> new Color(0xa35d0e);
            case "T13" -> new Color(0x216793);
            default -> new Color(0x923b49);
        });
        JPanel artwork = new JPanel() {
            @Override public void doLayout() {
                poster.setBounds(0, 0, getWidth(), getHeight());
                Dimension size = badge.getPreferredSize();
                badge.setBounds(10, 10, size.width, size.height);
            }

            @Override protected void paintChildren(Graphics g) {
                Graphics2D clipped = (Graphics2D) g.create();
                try {
                    clipped.clip(new java.awt.geom.RoundRectangle2D.Double(
                        0, 0, getWidth(), getHeight(), 24, 24));
                    super.paintChildren(clipped);
                } finally {
                    clipped.dispose();
                }
            }
        };
        artwork.setLayout(null);
        artwork.setOpaque(false);
        artwork.setPreferredSize(new Dimension(188, 290));
        artwork.add(badge);
        artwork.add(poster);
        cover.setContentAreaFilled(false);
        cover.add(artwork);
        JPanel info = panel(new GridLayout(0, 1, 0, 3), BG);
        JButton title = button(name,false,frame,() -> detail(movie));
        title.setFont(title.getFont().deriveFont(Font.BOLD,17f));
        title.setForeground(new Color(0x07578e));
        title.setContentAreaFilled(false);
        title.setOpaque(false);
        title.setBorder(pad(0));
        title.setHorizontalAlignment(SwingConstants.LEFT);
        title.setToolTipText(name);
        info.add(title);
        String genres = "Thể loại: " + movie.s("genres");
        JLabel genre = label(genres,13,INK,false);
        genre.setToolTipText(genres);
        info.add(genre);
        info.add(label("Thời lượng: " + movie.i("minutes") + " phút",13,INK,false));
        info.add(label("Ngày khởi chiếu: " + movie.date("release_date").format(DATE),13,INK,true));
        if (user.admin() && movie.b("scheduled")) {
            info.add(label("Đã được đặt lịch",12,ACCENT,true));
        }
        JPanel card = panel(new BorderLayout(0, 8), BG);
        card.add(cover, BorderLayout.NORTH);
        card.add(info, BorderLayout.CENTER);
        if (NOW.equals(status) || PRESALE.equals(status)) {
            String bookingLabel = NOW.equals(status) ? "Mua vé" : "Đặt trước";
            card.add(button(bookingLabel,true,frame,() -> new BookingDialog(this,movie).shows()),
                BorderLayout.SOUTH);
        }
        return card;
    }
    private void openSchedule(JDialog detail, Row movie, boolean edit) throws Exception {
        if (new ScheduleDialog(cinema,user,movie,edit).show(detail)) {
            moviePage(movie.s("status"));
        }
    }

    private void detail(Row movie) {
        JPanel root = panel(new BorderLayout(18,12),WHITE);
        JPanel left = panel(new FlowLayout(),WHITE);
        left.add(picture(movie.image("poster"),180,260,"Alpha Cinema"));
        root.add(left,BorderLayout.WEST);
        Rectangle screen = frame.getGraphicsConfiguration().getBounds();
        Insets inset = Toolkit.getDefaultToolkit().getScreenInsets(frame.getGraphicsConfiguration());
        int width = Math.min(1160, screen.width - inset.left - inset.right - 32);
        int textWidth = width - 254;
        int maxHeight = screen.height - inset.top - inset.bottom - 32;
        JPanel info = panel(new BorderLayout(0,12), WHITE);
        Font titleFont = new Font("Segoe UI", Font.BOLD, 25);
        String name = String.join("\n", wrapDetail(movie.s("title"), titleFont, textWidth));
        JTextArea title = detailText(titleFont, name);
        info.add(title, BorderLayout.NORTH);
        Font bodyFont = new Font("Segoe UI", Font.PLAIN, 15);
        JTextArea body = detailText(bodyFont, "");
        info.add(body, BorderLayout.CENTER);
        String description = String.join("\n",
            rating(movie.s("rating")), movie.s("genres"),
            movie.i("minutes") + " phút  ·  " + movie.s("language"),
            "Khởi chiếu " + movie.date("release_date").format(DATE),
            "Đạo diễn: " + movie.s("director"), "Diễn viên: " + movie.s("cast_names"),
            "", "Nội dung", movie.s("synopsis"));
        var lines = wrapDetail(description, bodyFont, textWidth);
        int lineHeight = body.getFontMetrics(bodyFont).getHeight();
        int linesPerPage = Math.max(1, (maxHeight - title.getPreferredSize().height - 235) / lineHeight);
        int pageCount = 1 + (lines.size() - 1) / linesPerPage;
        root.add(info, BorderLayout.CENTER);
        JPanel controls = row(WHITE);
        root.add(controls, BorderLayout.SOUTH);
        JDialog d = dialog(frame,"Thông tin phim",root,width,490);
        d.setResizable(false);
        int[] pageNumber = {0};
        Runnable showPage = () -> {
            int start = pageNumber[0] * linesPerPage;
            int end = Math.min(lines.size(), start + linesPerPage);
            body.setText(String.join("\n",lines.subList(start,end)));
            body.setCaretPosition(0);
        };
        showPage.run();
        if (pageCount > 1) {
            JPanel navigation = row(WHITE);
            JLabel indicator = label("",13,MUTED,false);
            JButton previous = button("Trang trước",false,d,() -> {});
            JButton next = button("Trang sau",false,d,() -> {});
            Runnable updatePage = () -> {
                showPage.run();
                indicator.setText("Trang " + (pageNumber[0] + 1) + " / " + pageCount);
                previous.setEnabled(pageNumber[0] > 0);
                next.setEnabled(pageNumber[0] + 1 < pageCount);
            };
            previous.addActionListener(e -> { pageNumber[0]--; updatePage.run(); });
            next.addActionListener(e -> { pageNumber[0]++; updatePage.run(); });
            navigation.add(previous);
            navigation.add(indicator);
            navigation.add(next);
            info.add(navigation, BorderLayout.SOUTH);
            updatePage.run();
        }
        int bodyHeight = Math.min(lines.size(),linesPerPage) * lineHeight + 8;
        body.setPreferredSize(new Dimension(textWidth + 12,bodyHeight));
        title.setPreferredSize(new Dimension(textWidth + 12,title.getPreferredSize().height));
        if (!movie.s("trailer").isEmpty()) controls.add(button("Trailer",false,d,() -> {
            URI link = URI.create(movie.s("trailer"));
            require("https".equalsIgnoreCase(link.getScheme()) || "http".equalsIgnoreCase(link.getScheme()),"Link trailer phải là HTTP hoặc HTTPS.");
            Desktop.getDesktop().browse(link);
        }));
        if (user.admin()) {
            controls.add(button("Sửa thông tin phim",false,d,() -> movieForm(d,cinema.movieForEdit(movie.i("id")))));
            JButton delete = button("Xóa phim",false,d,() -> {
                JPanel warning = column(WHITE);
                warning.add(label(movie.s("title"),16,INK,true));
                warning.add(label("Các suất chiếu chưa bán vé của phim cũng sẽ bị xóa.",14,INK,false));
                if (confirm(d,"Xóa phim",warning,"Xóa phim")) {
                    cinema.deleteMovie(user,movie.i("id"));
                    d.dispose();
                    moviePage(movie.s("status"));
                }
            });
            delete.setForeground(RED);
            controls.add(delete);
            controls.add(button("Set lịch chiếu",false,d,() -> openSchedule(d,movie,false)));
            controls.add(button("Sửa lịch chiếu",false,d,() -> openSchedule(d,movie,true)));
            JComboBox<String> status = new JComboBox<>(new String[]{"Sắp chiếu","Đang chiếu","Có thể đặt trước"});
            String[] keys = {UPCOMING,NOW,PRESALE};
            status.setSelectedIndex(Arrays.asList(keys).indexOf(movie.s("status")));
            controls.add(status);
            JLabel saved = label("",12,ACCENT,false);
            controls.add(saved);
            String[] savedStatus = {movie.s("status")};
            status.addActionListener(e -> {
                String target = keys[status.getSelectedIndex()];
                if (target.equals(savedStatus[0])) return;
                try {
                    cinema.changeStatus(user,movie.i("id"),target);
                    savedStatus[0] = target;
                    saved.setText("Đã lưu");
                    moviePage(movie.s("status"));
                } catch (Exception ex) {
                    status.setSelectedIndex(Arrays.asList(keys).indexOf(savedStatus[0]));
                    error(d,ex);
                }
            });
        } else if (!movie.s("status").equals(UPCOMING)) {
            controls.add(button("Chọn suất",true,d,() -> { d.dispose(); new BookingDialog(this,movie).shows(); }));
        }
        d.pack();
        d.setLocationRelativeTo(frame);
        d.setVisible(true);
    }



    private JTextArea detailText(Font font, String content) {
        JTextArea area = new JTextArea(content);
        area.setFont(font);
        area.setForeground(INK);
        area.setBackground(WHITE);
        area.setEditable(false);
        return area;
    }

    private java.util.List<String> wrapDetail(String content, Font font, int width) {
        var lines = new ArrayList<String>();
        var context = frame.getFontMetrics(font).getFontRenderContext();
        for (String paragraph : content.replace("\t", "    ").split("\\R", -1)) {
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }
            var text = new java.text.AttributedString(paragraph);
            text.addAttribute(java.awt.font.TextAttribute.FONT, font);
            var measurer = new java.awt.font.LineBreakMeasurer(text.getIterator(), context);
            while (measurer.getPosition() < paragraph.length()) {
                int start = measurer.getPosition();
                measurer.nextLayout(width);
                lines.add(paragraph.substring(start, measurer.getPosition()));
            }
        }
        return lines;
    }
    private void newMovie() {
        movieForm(frame,null);
    }

    private void movieForm(Window owner, Row movie) {
        boolean editing = movie != null;
        JPanel root = panel(new BorderLayout(0,10),WHITE);
        JTextField title = new JTextField(30), director = new JTextField(25), 
            language = new JTextField(25), trailer = new JTextField(25), genres = new JTextField(25);
        genres.setEditable(false);
        JTextArea cast = new JTextArea(3,30);
        cast.setLineWrap(true);
        cast.setWrapStyleWord(true);
        cast.setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        JScrollPane castScroll = new JScrollPane(cast);
        castScroll.setBorder(UIManager.getBorder("TextField.border"));
        JTextArea plot = new JTextArea(4,30);
        plot.setLineWrap(true);
        plot.setWrapStyleWord(true);
        plot.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        plot.setBackground(UIManager.getColor("TextField.background"));
        JScrollPane plotScroll = new JScrollPane(plot);
        plotScroll.setBorder(UIManager.getBorder("TextField.border"));
        JComboBox<String> rating = new JComboBox<>(RATINGS);
        JSpinner hours = new JSpinner(new SpinnerNumberModel(1,0,16,1));
        JSpinner mins = new JSpinner(new SpinnerNumberModel(30,0,59,1));
        JPanel duration = row(WHITE);
        duration.add(hours);
        duration.add(label("giờ",14,INK,false));
        duration.add(mins);
        duration.add(label("phút",14,INK,false));
        Set<LocalDate> release = new TreeSet<>();
        release.add(LocalDate.now());
        byte[][] poster = {null};
        JLabel filename = label("Chưa chọn ảnh",13,MUTED,false);
        JPanel posterField = row(WHITE);
        JPanel genreField = panel(new BorderLayout(8, 0), WHITE);
        JPanel dateField = row(WHITE);
        JButton date = new JButton(release.iterator().next().format(DATE));
        dateField.add(date);
        root.add(scroll(form("Tên phim",title,"Nội dung",plotScroll,"Đạo diễn",director,"Diễn viên",castScroll,
            "Thể loại",genreField,"Giới hạn tuổi",rating,"Thời lượng",duration,"Ngôn ngữ",language,
            "Ngày khởi chiếu",dateField,"Link trailer",trailer,"Poster",posterField)),BorderLayout.CENTER);
        JPanel footer = row(WHITE);
        root.add(footer,BorderLayout.SOUTH);
        JDialog d = dialog(owner,editing ? "Sửa thông tin phim" : "Thêm phim sắp chiếu",root,785,665);
        var draftFields = new LinkedHashMap<String,javax.swing.text.JTextComponent>();
        draftFields.put("title",title);
        draftFields.put("synopsis",plot);
        draftFields.put("director",director);
        draftFields.put("cast",cast);
        draftFields.put("genres",genres);
        draftFields.put("language",language);
        draftFields.put("trailer",trailer);
        if (editing) {
            draftFields.forEach((key,field) -> field.setText(movie.s(key.equals("cast") ? "cast_names" : key)));
            genres.setToolTipText(genres.getText());
            rating.setSelectedItem(movie.s("rating"));
            hours.setValue(movie.i("minutes") / 60);
            mins.setValue(movie.i("minutes") % 60);
            LocalDate releaseDate = movie.date("release_date");
            release.clear();
            release.add(releaseDate);
            date.setText(releaseDate.format(DATE));
            poster[0] = movie.image("poster");
            if (poster[0] != null) filename.setText("Đang dùng ảnh hiện tại");
        }
        var draftFile = java.nio.file.Path.of(".alpha-cinema", "movie-draft-" + user.id() + ".properties");
        JLabel draftStatus = label("",12,MUTED,false);
        if (!editing) footer.add(draftStatus);
        if (!editing) {
            try {
                byte[] saved = cinema.movieDraft(user);
                if (saved == null && java.nio.file.Files.exists(draftFile)) {
                    saved = java.nio.file.Files.readAllBytes(draftFile);
                    cinema.saveMovieDraft(user,saved);
                    java.nio.file.Files.deleteIfExists(draftFile);
                }
                if (saved != null) {
                    Properties draft = new Properties();
                    draft.load(new java.io.ByteArrayInputStream(saved));
                    draftFields.forEach((key,field) -> field.setText(draft.getProperty(key,"")));
                    rating.setSelectedItem(draft.getProperty("rating","P"));
                    hours.setValue(Integer.parseInt(draft.getProperty("hours","1")));
                    mins.setValue(Integer.parseInt(draft.getProperty("minutes","30")));
                    LocalDate savedDate = LocalDate.parse(draft.getProperty("release",LocalDate.now().toString()));
                    release.clear();
                    release.add(savedDate);
                    date.setText(savedDate.format(DATE));
                    String savedPoster = draft.getProperty("poster","");
                    if (!savedPoster.isEmpty()) {
                        poster[0] = Base64.getDecoder().decode(savedPoster);
                        filename.setText("Đã khôi phục ảnh");
                    }
                    draftStatus.setText("Đã khôi phục bản nháp");
                }
            } catch (Exception ex) {
                draftStatus.setText("Không đọc được bản nháp");
            }
        }
        Runnable saveDraft = () -> {
            Properties draft = new Properties();
            draftFields.forEach((key,field) -> draft.setProperty(key,field.getText()));
            draft.setProperty("rating",String.valueOf(rating.getSelectedItem()));
            draft.setProperty("hours",hours.getValue().toString());
            draft.setProperty("minutes",mins.getValue().toString());
            draft.setProperty("release",release.iterator().next().toString());
            if (poster[0] != null) draft.setProperty("poster",Base64.getEncoder().encodeToString(poster[0]));
            try {
                var bytes = new java.io.ByteArrayOutputStream();
                draft.store(bytes,"Alpha Cinema");
                cinema.saveMovieDraft(user,bytes.toByteArray());
                draftStatus.setText("Đã tự lưu bản nháp");
            } catch (Exception ex) {
                draftStatus.setText("Không lưu được bản nháp");
            }
        };
        javax.swing.Timer autosave = new javax.swing.Timer(400,e -> saveDraft.run());
        autosave.setRepeats(false);
        var draftListener = new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { if (!editing) autosave.restart(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { if (!editing) autosave.restart(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { if (!editing) autosave.restart(); }
        };
        draftFields.values().forEach(field -> field.getDocument().addDocumentListener(draftListener));
        rating.addActionListener(e -> autosave.restart());
        hours.addChangeListener(e -> autosave.restart());
        mins.addChangeListener(e -> autosave.restart());
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                if (autosave.isRunning()) {
                    autosave.stop();
                    saveDraft.run();
                }
            }
        });
        JPanel choices = panel(new GridLayout(0, 2, 12, 4), WHITE);
        JCheckBox[] genreOptions = new JCheckBox[GENRES.length];
        for (int i = 0; i < GENRES.length; i++) {
            JCheckBox option = new JCheckBox(GENRES[i]);
            option.setOpaque(false);
            genreOptions[i] = option;
            choices.add(option);
        }
        genreField.add(button("Chọn thể loại",false,d,() -> {
            var saved = Arrays.asList(genres.getText().split(", "));
            for (JCheckBox option : genreOptions) {
                option.setSelected(saved.contains(option.getText()));
            }
            if (confirm(d,"Chọn một hoặc nhiều thể loại",choices,"Xác nhận")) {
                String selectedGenres = String.join(", ", Arrays.stream(genreOptions)
                    .filter(JCheckBox::isSelected)
                    .map(JCheckBox::getText)
                    .toList());
                genres.setText(selectedGenres);
                genres.setToolTipText(selectedGenres.isEmpty() ? null : selectedGenres);
            }
        }), BorderLayout.WEST);
        genreField.add(genres, BorderLayout.CENTER);
        date.addActionListener(e -> run(d,() -> {
            Set<LocalDate> pending = new TreeSet<>(release);
            JPanel picker = new CalendarPanel(YearMonth.from(release.iterator().next()),pending,false,day -> true,m -> {},() -> {});
            picker.setPreferredSize(new Dimension(330,285));
            if (confirm(d,"Ngày khởi chiếu",picker,"Xác nhận")) {
                release.clear();
                release.addAll(pending);
                date.setText(release.iterator().next().format(DATE));
                if (!editing) autosave.restart();
            }
        }));
        posterField.add(button("Chọn ảnh",false,d,() -> {
            byte[] image = chooseImage(d);
            if (image != null) { poster[0]=image; filename.setText("Đã chọn ảnh"); if (!editing) autosave.restart(); }
        }));
        posterField.add(filename);
        if (!editing) footer.add(button("Đặt lại",false,d,() -> {
            for (JTextField field : new JTextField[]{title,director,language,trailer,genres}) field.setText("");
            plot.setText("");
            cast.setText("");
            genres.setToolTipText(null);
            rating.setSelectedIndex(0);
            hours.setValue(1);
            mins.setValue(30);
            release.clear();
            release.add(LocalDate.now());
            date.setText(release.iterator().next().format(DATE));
            poster[0]=null;
            filename.setText("Chưa chọn ảnh");
            autosave.stop();
            cinema.saveMovieDraft(user,null);
            java.nio.file.Files.deleteIfExists(draftFile);
            draftStatus.setText("");
        }));
        footer.add(button(editing ? "Lưu thay đổi" : "Thêm phim",true,d,() -> {
            hours.commitEdit();
            mins.commitEdit();
            int length = (int) hours.getValue()*60+(int) mins.getValue();
            require(length >= 1 && length <= 1005,"Nhập thời lượng từ 1 phút đến 16 giờ 45 phút.");
            require(!plot.getText().isBlank(),"Nhập nội dung phim.");
            String link = text(trailer,1000);
            if (!link.isEmpty()) {
                URI uri = URI.create(link);
                require(uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())),
                    "Link trailer phải là URL HTTP hoặc HTTPS hợp lệ.");
            }
            String castNames = cast.getText().strip();
            require(!castNames.isEmpty(),"Nhập tên diễn viên.");
            require(castNames.length() <= 4000,"Danh sách diễn viên tối đa 4.000 ký tự.");
            String filmTitle = required(title,200,"tên phim");
            String filmDirector = required(director,150,"đạo diễn");
            String filmGenres = required(genres,350,"thể loại");
            String filmLanguage = required(language,90,"ngôn ngữ");
            String ageRating = (String)rating.getSelectedItem();
            LocalDate releaseDate = release.iterator().next();
            if (editing) {
                cinema.updateMovie(user,movie.i("id"),filmTitle,plot.getText().strip(),filmDirector,castNames,
                    filmGenres,ageRating,length,filmLanguage,releaseDate,link,poster[0]);
                d.dispose();
                owner.dispose();
                moviePage(movie.s("status"));
            } else {
                cinema.addMovie(user,filmTitle,plot.getText().strip(),filmDirector,castNames,
                    filmGenres,ageRating,length,filmLanguage,releaseDate,link,poster[0]);
                autosave.stop();
                d.dispose();
                java.nio.file.Files.deleteIfExists(draftFile);
                moviePage(UPCOMING);
            }
        }));
        d.setVisible(true);
    }

    private void createAccount() {
        JTextField name = new JTextField(22), username = new JTextField(22), email = new JTextField(22), phone = new JTextField(22);
        JPasswordField password = new JPasswordField(22);
        JComboBox<String> role = new JComboBox<>(new String[]{"Thu ngân","Quản lý (admin)"});
        JPanel p = panel(new BorderLayout(0,12),WHITE);
        p.add(form("Họ và tên",name,"Tên đăng nhập",username,"Mật khẩu",password,"Email",email,"Số điện thoại",phone,"Loại tài khoản",role), BorderLayout.CENTER);
        JDialog d = dialog(frame,"Tạo tài khoản",p,530,405);
        JButton submit = button("Tạo tài khoản",true,d,() -> {
            char[] secret = password.getPassword();
            try {
                cinema.createAccount(user,name.getText().strip(),username.getText().strip(),secret,
                    email.getText().strip(),phone.getText().strip(),role.getSelectedIndex() == 1);
                d.dispose();
                JOptionPane.showMessageDialog(frame,"Đã tạo tài khoản. Bạn có thể đăng nhập.");
            } finally { Arrays.fill(secret,'\0'); }
        });
        JPanel row = row(WHITE);
        row.add(submit);
        p.add(row,BorderLayout.SOUTH);
        d.getRootPane().setDefaultButton(submit);
        d.setVisible(true);
    }

    private void manageAccounts() throws Exception {
        JTable table = table("Họ tên","Tên đăng nhập","Email","Số điện thoại","Chức vụ");
        table.getColumnModel().getColumn(0).setPreferredWidth(190);
        table.getColumnModel().getColumn(2).setPreferredWidth(235);
        table.setAutoCreateRowSorter(true);
        JPanel body = panel(new BorderLayout(0,10),WHITE);
        body.add(scroll(table),BorderLayout.CENTER);
        JPanel actions = row(WHITE);
        body.add(actions,BorderLayout.SOUTH);
        JDialog d = dialog(frame,"Quản lý tài khoản",body,900,450);
        var accounts = new ArrayList<Row>();
        Ui.Action refresh = () -> {
            var updated = cinema.accounts(user);
            accounts.clear();
            accounts.addAll(updated);
            clearTable(table);
            for (Row account : accounts) {
                String role = account.b("admin") ? "Quản lý" : account.b("staff") ? "Thu ngân" : "Khách hàng";
                tableRow(table,account.s("name"),account.s("username"),account.s("email"),account.s("phone"),role);
            }
        };
        actions.add(button("Sửa tài khoản đã chọn",false,d,() -> {
            if (editAccount(d,accounts.get(table.convertRowIndexToModel(selected(table))))) refresh.run();
        }));
        actions.add(button("Đổi mật khẩu tài khoản",false,d,() -> resetAccountPassword(d,accounts.get(table.convertRowIndexToModel(selected(table))))));
        JButton delete = button("Xóa tài khoản",false,d,() -> {
            Row account = accounts.get(table.convertRowIndexToModel(selected(table)));
            if (confirm(d,"Xóa tài khoản","Xóa tài khoản " + account.s("username") + "?","Xóa tài khoản")) {
                cinema.deleteAccount(user,account.i("id"));
                refresh.run();
            }
        });
        delete.setForeground(RED);
        actions.add(delete);
        refresh.run();
        d.setVisible(true);
    }

    private boolean editAccount(JDialog owner, Row account) throws Exception {
        require(account.b("admin") || account.b("staff"),"Chỉ được sửa chức vụ của tài khoản nhân viên.");
        JTextField name = new JTextField(account.s("name"),22);
        JTextField username = new JTextField(account.s("username"),22);
        JTextField email = new JTextField(account.s("email"),22);
        JTextField phone = new JTextField(account.s("phone"),22);
        JComboBox<String> role = new JComboBox<>(new String[]{"Thu ngân","Quản lý"});
        role.setSelectedIndex(account.b("admin") ? 1 : account.b("staff") ? 0 : -1);
        role.setEnabled(account.i("id") != user.id());
        JPanel form = form("Họ tên",name,"Tên đăng nhập",username,"Email",email,"Số điện thoại",phone,"Chức vụ",role);
        if (!confirm(owner,"Sửa tài khoản",form,"Lưu")) return false;
        require(role.getSelectedIndex() >= 0,"Chọn chức vụ Thu ngân hoặc Quản lý.");
        cinema.editAccount(user,account.i("id"),name.getText().strip(),username.getText().strip(),
            email.getText().strip(),phone.getText().strip(),role.getSelectedIndex()==1,role.getSelectedIndex()==0);
        return true;
    }

    private void resetAccountPassword(JDialog owner, Row account) throws Exception {
        JPasswordField password = new JPasswordField(22);
        JPasswordField repeat = new JPasswordField(22);
        JPanel fields = form("Mật khẩu mới",password,"Nhập lại mật khẩu",repeat);
        if (!confirm(owner,"Đổi mật khẩu · " + account.s("username"),fields,"Lưu")) return;
        char[] next = password.getPassword();
        char[] copy = repeat.getPassword();
        try {
            require(Arrays.equals(next,copy),"Hai mật khẩu mới không khớp.");
            cinema.resetAccountPassword(user,account.i("id"),next);
            JOptionPane.showMessageDialog(owner,"Đã đổi mật khẩu cho tài khoản " + account.s("username") + ".");
        } finally {
            Arrays.fill(next,'\0');
            Arrays.fill(copy,'\0');
        }
    }

    void changeOwnPassword() throws Exception {
        JPasswordField old = new JPasswordField(20), fresh = new JPasswordField(20), repeat = new JPasswordField(20);
        if (confirm(frame,"Đổi mật khẩu",form("Mật khẩu hiện tại",old,"Mật khẩu mới",fresh,"Nhập lại mật khẩu",repeat),"Lưu")) {
            char[] current = old.getPassword(), next = fresh.getPassword(), copy = repeat.getPassword();
            try {
                require(Arrays.equals(next,copy),"Hai mật khẩu mới không khớp.");
                cinema.changePassword(user,current,next);
                try { util.RememberedLogin.updatePassword(user.username(),next); }
                catch (java.io.IOException ex) {
                    JOptionPane.showMessageDialog(frame,"Đã đổi mật khẩu. Hãy đăng nhập lại để lưu tài khoản.");
                }
                JOptionPane.showMessageDialog(frame,"Đã đổi mật khẩu.");
            } finally {
                for (char[] chars : new char[][]{current,next,copy}) Arrays.fill(chars,'\0');
            }
        }
    }

    private void settings() throws Exception {
        JPanel body = panel(new BorderLayout(),BG);
        JPanel actions = user.admin() ? panel(new GridLayout(1,0,10,0),BG) : row(BG);
        body.add(actions,BorderLayout.NORTH);
        JButton change = button("Đổi mật khẩu",false,frame,this::changeOwnPassword);
        actions.add(change);
        if (user.admin()) {
            actions.add(button("Tạo tài khoản",false,frame,this::createAccount));
            actions.add(button("Quản lý tài khoản",false,frame,this::manageAccounts));
            actions.add(button("Quản lý banner",false,frame,this::manageBanners));
            String qrLabel = cinema.qr() == null ? "Tải ảnh QR"
                : "<html>Ảnh QR <span style='color:#b42318'>(đã có)</span></html>";
            JButton qr = button(qrLabel,false,frame,() -> {
                byte[] image = chooseImage(frame);
                if (image != null) {
                    cinema.updateQr(user,image);
                    settings();
                }
            });
            qr.setToolTipText("Tải hoặc thay ảnh QR thanh toán");
            actions.add(qr);
            for (Component action : actions.getComponents()) {
                ((JButton)action).setBorder(new javax.swing.border.EmptyBorder(9,6,9,6));
            }
        }
        page("Tính năng khác",body,null);
    }
}

