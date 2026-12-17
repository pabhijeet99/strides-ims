package com.technoboost.controller;

import com.technoboost.market.MarketFilter;

import java.util.List;

/** Query-string form of {@link MarketFilter}: ?year=2026&family=1&family=2&channel=3 ... */
public record MarketFilterParams(Integer year, List<Long> family, Long corporation, Long channel, Long superChannel,
                                 Long form, String marketType, Long molecule) {

    public MarketFilter toFilter() {
        return new MarketFilter(year, family == null || family.isEmpty() ? null : family, corporation, channel,
                superChannel, form, marketType == null || marketType.isBlank() ? null : marketType.toUpperCase(), molecule);
    }
}
