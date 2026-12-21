package com.technoboost.market;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Thresholds for the rule-based competitive insights, opportunities and risks (Competitor tab).
 * Bound from app.competitive.* in application.yml; every value has a documented default so the
 * rules work without configuration. No AI or external service is involved in applying them.
 *
 * @param shareChangePp       minimum change in share (percentage points) to call it a gain or a loss
 * @param fasterGrowthPp      a competitor "grows faster than Strides" when its growth exceeds Strides' by at least this
 * @param rapidGrowthPct      growth (%) at or above which a competitor is "growing rapidly"
 * @param minRelevantSharePct competitors below this share are ignored by the threat and weakening rules
 * @param lowSharePct         Strides share below this counts as "low share" for the headroom rule
 * @param growingMarketPct    market growth (%) at or above which a market is "growing"
 * @param weakeningPp         a competitor losing at least this share (pp) is "weakening"
 * @param overtakeGapPp       Strides is "within reach" of overtaking a competitor that is ahead by no more than this (pp)
 * @param chartCompanies      companies shown individually in charts; the rest are grouped as "All others"
 */
@ConfigurationProperties(prefix = "app.competitive")
public record CompetitiveRules(Double shareChangePp, Double fasterGrowthPp, Double rapidGrowthPct,
                               Double minRelevantSharePct, Double lowSharePct, Double growingMarketPct,
                               Double weakeningPp, Double overtakeGapPp, Integer chartCompanies) {

    public CompetitiveRules {
        shareChangePp = shareChangePp == null ? 0.5 : shareChangePp;
        fasterGrowthPp = fasterGrowthPp == null ? 5.0 : fasterGrowthPp;
        rapidGrowthPct = rapidGrowthPct == null ? 20.0 : rapidGrowthPct;
        minRelevantSharePct = minRelevantSharePct == null ? 2.0 : minRelevantSharePct;
        lowSharePct = lowSharePct == null ? 10.0 : lowSharePct;
        growingMarketPct = growingMarketPct == null ? 3.0 : growingMarketPct;
        weakeningPp = weakeningPp == null ? 1.0 : weakeningPp;
        overtakeGapPp = overtakeGapPp == null ? 5.0 : overtakeGapPp;
        chartCompanies = chartCompanies == null ? 8 : chartCompanies;
    }
}
