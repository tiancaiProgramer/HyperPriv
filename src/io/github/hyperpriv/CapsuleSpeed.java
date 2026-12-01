package io.github.hyperpriv;

import java.util.Locale;
import java.util.Objects;

final class CapsuleSpeed {
    private static final String[] PREFIXES = {"k", "m", "g", "t"};

    final String number, unit, upload, uploadPrefix;

    private CapsuleSpeed(String number, String unit, String upload, String uploadPrefix) {
        this.number = number;
        this.unit = unit;
        this.upload = upload;
        this.uploadPrefix = uploadPrefix;
    }

    static CapsuleSpeed total(String[] display) {
        return new CapsuleSpeed(display[0], display[1], null, null);
    }

    static CapsuleSpeed directions(double up, double down, boolean bits, Locale locale) {
        int base = bits ? 1000 : 1024;
        double factor = (bits ? 8d : 1d) / base;
        double upload = up * factor, download = down * factor;
        int upUnit = unitIndex(upload, base), downUnit = unitIndex(download, base);
        String prefix = upUnit == downUnit ? null : PREFIXES[upUnit];
        return new CapsuleSpeed(format(download, downUnit, base, locale),
                PREFIXES[downUnit] + (bits ? "b" : ""),
                format(upload, upUnit, base, locale), prefix);
    }

    private static int unitIndex(double amount, int base) {
        int index = 0;
        while (amount >= 999.5d && index < PREFIXES.length - 1) {
            index++;
            amount /= base;
        }
        return index;
    }

    private static String format(double amount, int index, int base, Locale locale) {
        double value = amount / Math.pow(base, index);
        String pattern = value > 0 && value < 9.95d ? "%.1f" : "%.0f";
        return String.format(locale, pattern, value);
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof CapsuleSpeed)) return false;
        CapsuleSpeed speed = (CapsuleSpeed) other;
        return number.equals(speed.number) && unit.equals(speed.unit)
                && Objects.equals(upload, speed.upload) && Objects.equals(uploadPrefix, speed.uploadPrefix);
    }

    @Override public int hashCode() {
        return Objects.hash(number, unit, upload, uploadPrefix);
    }
}
