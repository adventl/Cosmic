package client;

public enum AutoLootMode {
    OFF(0, "off"),
    AUTO(1, "auto"),
    VAC(2, "vac");

    private final int id;
    private final String commandName;

    AutoLootMode(int id, String commandName) {
        this.id = id;
        this.commandName = commandName;
    }

    public int getId() {
        return id;
    }

    public String getCommandName() {
        return commandName;
    }

    public boolean isEnabled() {
        return this != OFF;
    }

    public static AutoLootMode fromId(int id) {
        for (AutoLootMode mode : values()) {
            if (mode.id == id) {
                return mode;
            }
        }

        return OFF;
    }

    public static AutoLootMode fromCommandName(String commandName) {
        for (AutoLootMode mode : values()) {
            if (mode.commandName.equalsIgnoreCase(commandName)) {
                return mode;
            }
        }

        return null;
    }
}
