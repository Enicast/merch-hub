package ru.merchhub.prototype;

import java.security.SecureRandom;
import java.util.Locale;

final class RecoveryCode {
    private static final String SYMBOLS="23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    static String create() {
        SecureRandom rng=new SecureRandom();
        StringBuilder code=new StringBuilder();
        for (int i=0;i<20;i++) code.append(SYMBOLS.charAt(rng.nextInt(SYMBOLS.length())));
        return code.toString();
    }

    static String clean(String value) {
        return value.replaceAll("[\\s-]","").toUpperCase(Locale.ROOT);
    }

    static String display(String value) {
        return value.replaceAll("(.{5})(?!$)","$1 ");
    }
}
