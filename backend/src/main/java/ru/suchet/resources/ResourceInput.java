package ru.suchet.resources;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class ResourceInput {
    private ResourceInput() {}

    static String text(String value, String field, int limit) {
        if (value == null || value.isBlank() || value.strip().length() > limit) {
            throw invalid("Заполните поле «" + field + "» (до " + limit + " символов).");
        }
        return value.strip();
    }

    static LocalDate date(LocalDate value) {
        if (value == null || value.getYear() < 1900 || value.getYear() > 9999) {
            throw invalid("Укажите дату.");
        }
        return value;
    }

    static BigDecimal amount(BigDecimal value, int integerDigits, String field) {
        if (value == null || value.signum() < 0 || value.compareTo(BigDecimal.TEN.pow(integerDigits)) >= 0
                || value.stripTrailingZeros().scale() > 6) {
            throw invalid("Укажите неотрицательное значение поля «" + field + "» с точностью до 6 знаков.");
        }
        return value;
    }

    static String decimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
