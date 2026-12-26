package com.lumora.shop.shipping;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.regex.Pattern;

/** Heuristic delivery-date estimator from Indian 6-digit pincodes (used only to suggest a date to the admin). */
public final class DeliveryEstimator {

    private static final Pattern PINCODE = Pattern.compile("^[1-9][0-9]{5}$");

    private DeliveryEstimator() {}

    public static boolean isValidPincode(String pincode) {
        return pincode != null && PINCODE.matcher(pincode.trim()).matches();
    }

    public static LocalDate estimate(String originPincode, String destinationPincode, LocalDate orderDate) {
        LocalDate base = orderDate == null ? LocalDate.now() : orderDate;
        if (!isValidPincode(originPincode) || !isValidPincode(destinationPincode)) {
            return skipSunday(base.plusDays(5));
        }
        String origin = originPincode.trim();
        String dest = destinationPincode.trim();
        int days;
        if (origin.equals(dest)) {
            days = 2;
        } else if (origin.substring(0, 3).equals(dest.substring(0, 3))) {
            days = 3;
        } else if (origin.charAt(0) == dest.charAt(0)) {
            days = 4;
        } else {
            days = 6;
        }
        return skipSunday(base.plusDays(days));
    }

    private static LocalDate skipSunday(LocalDate date) {
        return date.getDayOfWeek() == DayOfWeek.SUNDAY ? date.plusDays(1) : date;
    }
}
