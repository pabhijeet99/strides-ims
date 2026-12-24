package com.technoboost.market;

import java.util.ArrayList;
import java.util.List;

/**
 * The one opportunity-score method used by the portfolio, the product details page and the Competitor tab.
 * Score (0-100) = 35 x market-size percentile + 25 x market-growth percentile + 25 x share headroom
 * (1 - Strides share) + 15 x low competition (1 - percentile of the number of companies).
 * Percentiles are taken within the population of the same level (all molecules, or all products) in the same
 * period and filter scope, so a score is only comparable with scores of the same level and scope.
 */
public final class OpportunityScore {

    public static final double W_SIZE = 35, W_GROWTH = 25, W_HEADROOM = 25, W_COMPETITION = 15;
    public static final String METHOD = "35% market size percentile + 25% market growth percentile + 25% share headroom "
            + "(100% minus Strides share) + 15% low competition (fewer companies). Percentiles within the same level and filters.";

    private OpportunityScore() {
    }

    public record Input(double marketSales, Double marketGrowthPct, Double sharePct, int companies) {
    }

    public record Result(double score, double sizePts, double growthPts, double headroomPts, double competitionPts) {
    }

    public static List<Result> score(List<Input> rows) {
        List<Double> sizes = rows.stream().map(Input::marketSales).sorted().toList();
        List<Double> growths = rows.stream().map(r -> r.marketGrowthPct() == null ? 0 : r.marketGrowthPct()).sorted().toList();
        List<Double> comps = rows.stream().map(r -> (double) r.companies()).sorted().toList();
        List<Result> out = new ArrayList<>(rows.size());
        for (Input r : rows) {
            double size = W_SIZE * percentile(sizes, r.marketSales());
            double growth = W_GROWTH * percentile(growths, r.marketGrowthPct() == null ? 0 : r.marketGrowthPct());
            double headroom = W_HEADROOM * (1 - (r.sharePct() == null ? 0 : r.sharePct() / 100.0));
            double competition = W_COMPETITION * (1 - percentile(comps, r.companies()));
            double score = Math.round((size + growth + headroom + competition) * 10) / 10.0;
            out.add(new Result(score, round1(size), round1(growth), round1(headroom), round1(competition)));
        }
        return out;
    }

    static double percentile(List<Double> sorted, double v) {
        if (sorted.size() <= 1) return 0.5;
        int below = 0;
        for (double s : sorted) if (s < v) below++;
        return below / (double) (sorted.size() - 1);
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
