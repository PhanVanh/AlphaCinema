package model;

public record User(int id, String name, String username, boolean admin, boolean staff) {
    public boolean customer() { return !admin && !staff; }
}

