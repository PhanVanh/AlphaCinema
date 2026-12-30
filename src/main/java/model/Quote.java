package model;

import java.util.List;

public record Quote(List<Ticket> tickets, List<Food> food, String code, int percent,
                    long ticketTotal, long foodTotal, long discount, long total, String signature,
                    Loyalty loyalty, long pointsAvailable, long pointsEarned, long pointsSpent) {
    public enum LoyaltyMode { EARN, SPEND }

    public record Loyalty(Integer customerId, LoyaltyMode mode, String requestedPoints) {
        public Loyalty(int customerId,LoyaltyMode mode) {
            this(customerId,mode,"");
        }
    }
}

