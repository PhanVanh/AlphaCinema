package model;

import java.time.LocalDateTime;

public record Slot(int id, int movieId, int room, LocalDateTime start, LocalDateTime end, boolean locked, int sold, boolean bookingOverride,
                   LocalDateTime bookingCutoff) {}
