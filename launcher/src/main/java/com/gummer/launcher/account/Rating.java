package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 21.12.2026 (гаммер: «окремо від лайків додай всьому в "спільноті" рейтинг, від 1 до 5 зірочок»): оцінка збірки,
 * інтерфейсу чи скріншота. Середня з одним знаком, скільки оцінок і моя (0: не оцінював). Свою роботу оцінити не можна
 * (сервер: rate_own).
 */
public final class Rating {
    public final double avg;
    public final int votes, mine;

    public Rating(double avg, int votes, int mine) {
        this.avg = avg;
        this.votes = votes;
        this.mine = mine;
    }

    static Rating of(JsonNode n) {
        return new Rating(n.path("rating").asDouble(0), n.path("votes").asInt(0), n.path("stars").asInt(0));
    }
}
