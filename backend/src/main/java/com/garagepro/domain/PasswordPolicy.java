package com.garagepro.domain;

/** Minimal password rules shared by registration and password change. */
public final class PasswordPolicy {
    private PasswordPolicy() {}

    public static String violation(String password) {
        if (password == null || password.length() < 8) return "Password must be at least 8 characters";
        if (password.length() > 100) return "Password must not exceed 100 characters";
        boolean letter = false, digit = false;
        for (char c : password.toCharArray()) {
            if (Character.isLetter(c)) letter = true;
            if (Character.isDigit(c)) digit = true;
        }
        if (!letter || !digit) return "Password must contain at least one letter and one number";
        return null;
    }
}
