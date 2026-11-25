package ru.suchet.resources;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

enum ResourceKind {
    ELECTRICITY, HEAT, WATER, GAS;

    enum Unit { KWH, GCAL, M3 }

    static void validate(ResourceKind resource, Unit unit) {
        boolean valid = resource != null && unit != null && switch (resource) {
            case ELECTRICITY -> unit == Unit.KWH;
            case HEAT -> unit == Unit.GCAL || unit == Unit.KWH;
            case WATER, GAS -> unit == Unit.M3;
        };
        if (!valid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите ресурс и подходящую единицу измерения.");
        }
    }
}
