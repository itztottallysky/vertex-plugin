package com.lifestealsmp.abilities;

/** The inputs a server can actually detect. (F and Q are deliberately not included.) */
public enum Trigger {
    RIGHT_CLICK("Right-click"),
    SHIFT_RIGHT_CLICK("Shift + Right-click"),
    DOUBLE_SNEAK("Double-tap Shift"),
    SNEAK_JUMP("Shift + Jump"),
    SHIFT_SCROLL_UP("Shift + Scroll Up"),
    SHIFT_SCROLL_DOWN("Shift + Scroll Down"),
    NONE("Disabled");

    public final String label;

    Trigger(String label) { this.label = label; }

    public static Trigger parse(String s, Trigger fallback) {
        if (s == null) return fallback;
        try { return valueOf(s.toUpperCase()); } catch (IllegalArgumentException e) { return fallback; }
    }
}
