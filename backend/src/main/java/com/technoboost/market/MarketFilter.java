package com.technoboost.market;

import java.util.List;

/**
 * Analytic filter shared by dashboards, analytics screens, reports and the AI
 * assistant. All fields are optional. {@code year} = MAT year (null = latest).
 */
public record MarketFilter(Integer year, List<Long> familyIds, Long corporationId, Long channelId,
                           Long superChannelId, Long formId, String marketType, Long moleculeId) {

    public static MarketFilter none() {
        return new MarketFilter(null, null, null, null, null, null, null, null);
    }

    public MarketFilter withYear(Integer y) {
        return new MarketFilter(y, familyIds, corporationId, channelId, superChannelId, formId, marketType, moleculeId);
    }

    public MarketFilter withFamilies(List<Long> ids) {
        return new MarketFilter(year, ids, corporationId, channelId, superChannelId, formId, marketType, moleculeId);
    }

    public MarketFilter withCorporation(Long id) {
        return new MarketFilter(year, familyIds, id, channelId, superChannelId, formId, marketType, moleculeId);
    }

    public MarketFilter withChannel(Long id) {
        return new MarketFilter(year, familyIds, corporationId, id, superChannelId, formId, marketType, moleculeId);
    }

    public MarketFilter withSuperChannel(Long id) {
        return new MarketFilter(year, familyIds, corporationId, channelId, id, formId, marketType, moleculeId);
    }
}
