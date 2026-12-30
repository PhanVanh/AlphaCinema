package model;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;

public record Row(Map<String,Object> data) {
    public boolean missing(String key) { return data.get(key) == null; }
    public String s(String key) { return Objects.toString(data.get(key), ""); }
    public int i(String key) { return ((Number) data.get(key)).intValue(); }
    public long l(String key) { return ((Number) data.get(key)).longValue(); }
    public boolean b(String key) { return Boolean.TRUE.equals(data.get(key)); }
    public byte[] image(String key) { return (byte[]) data.get(key); }
    public LocalDateTime time(String key) { return ((Timestamp) data.get(key)).toLocalDateTime(); }
    public LocalDate date(String key) { return ((java.sql.Date) data.get(key)).toLocalDate(); }
}

