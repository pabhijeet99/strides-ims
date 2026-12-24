package com.technoboost.market;

import com.technoboost.market.AnalyticsService.FamilyRow;
import com.technoboost.market.AnalyticsService.Kpis;
import com.technoboost.market.MarketCube.Dim;
import com.technoboost.market.MarketCube.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Business Insights sub-tab of the Competitor tab: a fixed catalogue of insight cards (title, description,
 * business rule, implication and suggested action are predefined). Supporting figures and whether a card's rule
 * fires are calculated from the published dataset with simple arithmetic. No AI service is called, nothing is
 * estimated, and a card whose figures cannot be calculated from the loaded data is shown as a monitoring area.
 */
@Service
@RequiredArgsConstructor
public class CompetitorInsightsService {

    /** OBSERVED: figures calculated. TRIGGERED / NOT_TRIGGERED: the rule fired or did not. MONITORING: no data for it. */
    public record Item(Long familyId, String name, String detail) {
    }

    public record Card(String id, String category, String title, String description, String rule, String status,
                       String metric, String metricNote, String implication, String action, List<Item> items) {
    }

    // Thresholds of the predefined business rules.
    static final double SHARE_MOVE_PP = 2.0;
    static final double GROWTH_BAND_PCT = 3.0;
    static final double HIGH_GROWTH_PCT = 10.0;
    static final double LOW_SHARE_PCT = 10.0;
    static final double LEADERSHIP_GAP_PP = 5.0;
    static final double PRICE_DROP_PCT = -10.0;
    static final double CONTRACTION_PCT = -5.0;
    static final double TOP1_CONCENTRATION_PCT = 15.0;
    static final double TOP5_CONCENTRATION_PCT = 50.0;
    static final double MIN_MARKET = 1_000_000;
    static final double MIN_COMPETITOR_SHARE = 2.0;
    static final int MAX_ITEMS = 6;

    private final AnalyticsService analytics;
    private final MarketCube cube;
    private final NoPresenceService noPresence;

    /** Per molecule: share of every company this period and the previous one. */
    private record Mol(Long id, String name, double market, double marketPrev, Map<Long, double[]> corp, Map<Long, String> names) {
        double share(long c, boolean prev) {
            double[] v = corp.get(c);
            double tot = prev ? marketPrev : market;
            return v == null || tot <= 0 ? 0 : (prev ? v[1] : v[0]) / tot * 100;
        }

        List<Long> ranked(boolean prev) {
            return corp.entrySet().stream().filter(e -> (prev ? e.getValue()[1] : e.getValue()[0]) > 0)
                    .sorted(Comparator.comparingDouble((Map.Entry<Long, double[]> e) -> -(prev ? e.getValue()[1] : e.getValue()[0])))
                    .map(Map.Entry::getKey).toList();
        }
    }

    public Map<String, Object> insights(MarketFilter f) {
        int y = analytics.year(f);
        int py = y - 1;
        long client = analytics.clientId();
        String cur = analytics.periodName(y);
        String prev = analytics.periodName(py);

        Kpis k = analytics.kpis(f);
        boolean empty = k.marketSales() <= 0;
        // Growth-based rules need sales in the previous period within the same filters, not just the period in the file.
        boolean comparable = analytics.years().contains(py) && k.marketSalesPrev() > 0;
        List<FamilyRow> portfolio = analytics.portfolio(f);
        List<FamilyRow> present = portfolio.stream().filter(r -> r.clientSales() > 0).toList();
        Map<Long, Mol> mols = molecules(f, y, py);
        double stridesTotal = present.stream().mapToDouble(FamilyRow::clientSales).sum();

        double stridesUnits = 0, stridesUnitsPrev = 0;
        for (Row r : cube.annual(f, Dim.CORPORATION)) {
            if (r.id(Dim.CORPORATION) == client) {
                stridesUnits = r.units(y);
                stridesUnitsPrev = r.units(py);
            }
        }

        List<Card> cards = new ArrayList<>();
        String needPrev = "There are no " + prev + " sales in the selected filters to compare with, so this is shown as an area to monitor.";

        // ------------------------------------------------------------ Business observations
        cards.add(card("rank", "OBSERVATION", "Market rank and competitive positioning",
                "Where Strides stands among all companies selling in the tracked market.",
                "Strides rank and share by value (US$) across the tracked market.",
                k.clientRank() == null ? "MONITORING" : "OBSERVED",
                k.clientRank() == null ? null : "#" + k.clientRank() + " of " + k.corporations() + " · " + pct1(k.clientSharePct()) + " share",
                comparable && k.shareChangePp() != null ? signedPp(k.shareChangePp()) + " share vs " + prev : null,
                "Rank and share show negotiating strength with wholesalers and buying groups.",
                "Track rank and share every period; investigate any loss of position.", List.of()));

        Double valueG = comparable ? AnalyticsService.pct(k.clientSales(), k.clientSalesPrev()) : null;
        Double volG = comparable ? AnalyticsService.pct(stridesUnits, stridesUnitsPrev) : null;
        cards.add(card("value-volume", "OBSERVATION", "Value growth versus volume growth",
                "Whether Strides sales growth comes from selling more units or from price and product mix.",
                "Strides sales value growth compared with Strides unit growth versus " + prev + ".",
                valueG == null || volG == null ? "MONITORING" : "OBSERVED",
                valueG == null || volG == null ? null : "Value " + signedPct(valueG) + " · volume " + signedPct(volG),
                valueG == null || volG == null ? needPrev : (valueG > volG ? "Value is growing faster than volume (price or mix)." : "Volume is growing faster than value (lower prices or mix)."),
                "Growth driven only by price is exposed when prices fall; growth driven only by volume can hide margin loss.",
                "Review price and mix by molecule alongside unit trends.", List.of()));

        List<FamilyRow> bySales = present.stream().sorted(Comparator.comparingDouble(FamilyRow::clientSales).reversed()).toList();
        double top1 = bySales.isEmpty() ? 0 : bySales.get(0).clientSales() / stridesTotal * 100;
        double top5 = bySales.stream().limit(5).mapToDouble(FamilyRow::clientSales).sum() / (stridesTotal == 0 ? 1 : stridesTotal) * 100;
        cards.add(card("concentration", "OBSERVATION", "Revenue concentration across molecules",
                "How much of Strides revenue depends on its largest molecules.",
                "Share of Strides sales from the largest molecule and the top 5 molecules.",
                bySales.isEmpty() ? "MONITORING" : "OBSERVED",
                bySales.isEmpty() ? null : "Top molecule " + pct1(top1) + " · top 5 " + pct1(top5),
                bySales.isEmpty() ? null : bySales.get(0).name() + " is the largest molecule.",
                "High concentration means one competitor entry or price drop can move total revenue.",
                "Watch the largest molecules most closely for entrants and price changes.",
                items(bySales, MAX_ITEMS, r -> money(r.clientSales()) + " · " + pct1(r.clientSales() / stridesTotal * 100) + " of Strides sales")));

        long led = present.stream().filter(r -> Integer.valueOf(1).equals(r.clientRank())).count();
        long ledPrev = comparable ? mols.values().stream().filter(m -> !m.ranked(true).isEmpty() && m.ranked(true).get(0) == client).count() : -1;
        cards.add(card("leadership", "OBSERVATION", "Molecule-level market leadership",
                "In how many molecules Strides is the market leader.",
                "Molecules where Strides is #1 by value, out of the molecules where it sells.",
                present.isEmpty() ? "MONITORING" : "OBSERVED",
                present.isEmpty() ? null : led + " of " + present.size() + " molecules led",
                ledPrev >= 0 ? ledPrev + " led in " + prev : null,
                "Leadership usually brings preferred-supplier status and better contract terms.",
                "Protect led molecules; target close #2 positions.",
                items(present.stream().filter(r -> Integer.valueOf(1).equals(r.clientRank()))
                        .sorted(Comparator.comparingDouble(FamilyRow::marketSales).reversed()).toList(), MAX_ITEMS,
                        r -> pct1(r.sharePct()) + " share of " + money(r.marketSales()))));

        cards.add(card("growth-vs-market", "OBSERVATION", "Market growth versus Strides growth",
                "Whether Strides is outgrowing or lagging the market.",
                "Strides sales growth compared with total market growth versus " + prev + ".",
                comparable && k.clientGrowthPct() != null && k.marketGrowthPct() != null ? "OBSERVED" : "MONITORING",
                comparable && k.clientGrowthPct() != null && k.marketGrowthPct() != null
                        ? "Strides " + signedPct(k.clientGrowthPct()) + " · market " + signedPct(k.marketGrowthPct()) : null,
                comparable ? null : needPrev,
                "Growing faster than the market means gaining share; slower means losing ground even when sales rise.",
                "Compare growth by molecule to find where Strides lags its markets.", List.of()));

        long gaining = comparable ? present.stream().filter(r -> r.shareChangePp() != null && r.shareChangePp() >= 0.5).count() : 0;
        long losing = comparable ? present.stream().filter(r -> r.shareChangePp() != null && r.shareChangePp() <= -0.5).count() : 0;
        long outgrowing = comparable ? present.stream().filter(r -> r.clientGrowthPct() != null && r.marketGrowthPct() != null
                && r.clientGrowthPct() > r.marketGrowthPct()).count() : 0;
        cards.add(card("portfolio", "OBSERVATION", "Portfolio performance",
                "How the Strides molecule portfolio is moving as a whole.",
                "Molecules gaining or losing at least 0.5 pp of share, and molecules where Strides grows faster than the market.",
                comparable && !present.isEmpty() ? "OBSERVED" : "MONITORING",
                comparable && !present.isEmpty() ? gaining + " gaining · " + losing + " losing share" : null,
                comparable ? "Strides outgrows the market in " + outgrowing + " of " + present.size() + " molecules." : needPrev,
                "A portfolio with more molecules losing share than gaining is under pressure even if total sales grow.",
                "Review the molecules losing share first.", List.of()));

        long grow = 0, stable = 0, decline = 0;
        double growS = 0, stableS = 0, declineS = 0;
        for (FamilyRow r : present) {
            if (r.marketGrowthPct() == null) continue;
            if (r.marketGrowthPct() > GROWTH_BAND_PCT) { grow++; growS += r.clientSales(); }
            else if (r.marketGrowthPct() < -GROWTH_BAND_PCT) { decline++; declineS += r.clientSales(); }
            else { stable++; stableS += r.clientSales(); }
        }
        cards.add(card("lifecycle", "OBSERVATION", "Growing, stable and declining molecules",
                "How much of Strides revenue sits in growing, stable or shrinking markets.",
                "Strides molecules grouped by market growth: above +" + fmt0(GROWTH_BAND_PCT) + "%, within ±" + fmt0(GROWTH_BAND_PCT) + "%, below -" + fmt0(GROWTH_BAND_PCT) + "%.",
                comparable && !present.isEmpty() ? "OBSERVED" : "MONITORING",
                comparable && !present.isEmpty() ? grow + " growing · " + stable + " stable · " + decline + " declining" : null,
                comparable ? "Strides sales: " + money(growS) + " growing, " + money(stableS) + " stable, " + money(declineS) + " declining." : needPrev,
                "Revenue in declining markets shrinks even when share is held.",
                "Balance the portfolio with launches in growing markets.", List.of()));

        // ------------------------------------------------------------ Business opportunities
        @SuppressWarnings("unchecked")
        Map<String, Object> np = noPresence.noPresence(f);
        Map<String, Object> npk = (Map<String, Object>) np.get("kpis");
        List<NoPresenceService.GapRow> gaps = (List<NoPresenceService.GapRow>) np.get("rows");
        int gapCount = ((Number) npk.get("skus")).intValue();
        cards.add(card("untapped", "OPPORTUNITY", "Untapped molecules, strengths, forms and packs",
                "Products the market buys that Strides does not sell.",
                "Molecule, form and strength combinations with market sales and no Strides sales.",
                gapCount > 0 ? "TRIGGERED" : "NOT_TRIGGERED",
                gapCount + " SKUs · " + money(((Number) npk.get("marketSales")).doubleValue()) + " market",
                npk.get("moleculesNotSold") + " molecules Strides does not sell at all.",
                "These are the largest pools of demand Strides is not serving.",
                "Screen the largest gaps for development, licensing or in-licensing. See No presence SKUs for the full list.",
                gaps.stream().limit(MAX_ITEMS).map(g -> new Item(g.familyId(), g.family() + " " + g.strength(),
                        money(g.marketSales()) + " · " + g.suppliers() + " suppliers")).toList()));

        List<Item> weak = new ArrayList<>();
        int weakCount = 0;
        if (comparable) {
            record W(Long fam, String fname, String corp, double from, double to, double market) {}
            List<W> ws = new ArrayList<>();
            for (Mol m : mols.values()) {
                if (m.share(client, false) <= 0) continue;
                for (Long c : m.corp().keySet()) {
                    if (c == client) continue;
                    double a = m.share(c, true), b = m.share(c, false);
                    if (a >= MIN_COMPETITOR_SHARE && b - a <= -1.0) ws.add(new W(m.id(), m.name(), m.names().get(c), a, b, m.market()));
                }
            }
            ws.sort(Comparator.comparingDouble(W::market).reversed());
            ws.stream().limit(MAX_ITEMS).forEach(w -> weak.add(new Item(w.fam(), w.fname(),
                    w.corp() + " " + pct1(w.from()) + " → " + pct1(w.to()))));
            weakCount = ws.size();
        }
        cards.add(card("competitor-weakness", "OPPORTUNITY", "Competitor weakness and declining market share",
                "Competitors losing share in molecules where Strides sells.",
                "A competitor with at least " + fmt0(MIN_COMPETITOR_SHARE) + "% share that lost 1 pp or more versus " + prev + ".",
                !comparable ? "MONITORING" : weak.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? weakCount + " competitor positions weakening" : null, comparable ? null : needPrev,
                "Share a competitor loses has to go somewhere; Strides can bid for those customers.",
                "Check supply and contract status of the weakening competitor and approach its customers.", weak));

        List<FamilyRow> growLow = comparable ? present.stream().filter(r -> r.marketGrowthPct() != null && r.marketGrowthPct() >= GROWTH_BAND_PCT
                && r.sharePct() != null && r.sharePct() < LOW_SHARE_PCT && r.marketSales() >= MIN_MARKET)
                .sorted(Comparator.comparingDouble(FamilyRow::marketSales).reversed()).toList() : List.of();
        cards.add(card("growing-low-share", "OPPORTUNITY", "Growing markets with low Strides market share",
                "Markets that are growing where Strides holds a small share.",
                "Market growth of at least " + fmt0(GROWTH_BAND_PCT) + "% and Strides share below " + fmt0(LOW_SHARE_PCT) + "%.",
                !comparable ? "MONITORING" : growLow.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? growLow.size() + " molecules · " + money(growLow.stream().mapToDouble(FamilyRow::marketSales).sum()) + " market" : null,
                comparable ? null : needPrev,
                "Growth can be won here without taking volume from entrenched competitors.",
                "Prioritise supply and contracting in these molecules.",
                items(growLow, MAX_ITEMS, r -> money(r.marketSales()) + " " + signedPct(r.marketGrowthPct()) + " · Strides " + pct1(r.sharePct()))));

        List<Item> lead = new ArrayList<>();
        int leadCount = 0;
        for (FamilyRow r : present.stream().sorted(Comparator.comparingDouble(FamilyRow::marketSales).reversed()).toList()) {
            if (!Integer.valueOf(2).equals(r.clientRank()) || r.leaderSharePct() == null || r.sharePct() == null) continue;
            double gap = r.leaderSharePct() - r.sharePct();
            if (gap <= LEADERSHIP_GAP_PP) {
                leadCount++;
                if (lead.size() < MAX_ITEMS) lead.add(new Item(r.id(), r.name(), "#2, " + fmt1(gap) + " pp behind " + r.leader()));
            }
        }
        cards.add(card("leadership-potential", "OPPORTUNITY", "Potential market leadership opportunities",
                "Molecules where Strides is a close second.",
                "Strides ranked #2 and within " + fmt0(LEADERSHIP_GAP_PP) + " pp of the leader's share.",
                present.isEmpty() ? "MONITORING" : leadCount > 0 ? "TRIGGERED" : "NOT_TRIGGERED",
                present.isEmpty() ? null : leadCount + " molecules within reach of #1", null,
                "A small share gain would make Strides the market leader in these molecules.",
                "Focus contract bids and supply reliability on these molecules.", lead));

        List<FamilyRow> hg = comparable ? portfolio.stream().filter(r -> r.marketGrowthPct() != null && r.marketGrowthPct() >= HIGH_GROWTH_PCT
                && r.marketSales() >= MIN_MARKET).sorted(Comparator.comparingDouble(FamilyRow::marketSales).reversed()).toList() : List.of();
        cards.add(card("high-growth", "OPPORTUNITY", "High-growth molecules",
                "Molecules whose market is growing fast, whether or not Strides sells them.",
                "Market growth of at least " + fmt0(HIGH_GROWTH_PCT) + "% and a market of at least " + money(MIN_MARKET) + ".",
                !comparable ? "MONITORING" : hg.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? hg.size() + " molecules" : null, comparable ? "Check whether growth is lasting or a one-off (for example a seasonal peak)." : needPrev,
                "Fast-growing markets can absorb new suppliers more easily.",
                "Confirm the growth is sustained before committing capacity.",
                items(hg, MAX_ITEMS, r -> money(r.marketSales()) + " " + signedPct(r.marketGrowthPct()) + (r.clientSales() > 0 ? " · Strides " + pct1(r.sharePct()) : " · Strides not present"))));

        List<NoPresenceService.GapRow> ext = gaps.stream().filter(NoPresenceService.GapRow::stridesInMolecule).toList();
        cards.add(card("extension", "OPPORTUNITY", "Portfolio extension opportunities",
                "Strengths or forms missing in molecules Strides already sells.",
                "Molecule, form and strength combinations with market sales and no Strides sales, in molecules where Strides sells.",
                ext.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                ext.size() + " SKUs · " + money(ext.stream().mapToDouble(NoPresenceService.GapRow::marketSales).sum()) + " market", null,
                "Extending existing molecules reuses the API, registrations and customer relationships Strides already has.",
                "Assess the missing strengths and forms for quick additions.",
                ext.stream().limit(MAX_ITEMS).map(g -> new Item(g.familyId(), g.family() + " " + g.strength(),
                        g.form() + " · " + money(g.marketSales()))).toList()));

        // ------------------------------------------------------------ Business risks
        List<FamilyRow> eroding = comparable ? present.stream().filter(r -> r.shareChangePp() != null && r.shareChangePp() <= -SHARE_MOVE_PP)
                .sorted(Comparator.comparingDouble(FamilyRow::shareChangePp)).toList() : List.of();
        cards.add(card("share-erosion", "RISK", "Market share erosion",
                "Molecules where Strides is losing share.",
                "Strides share down " + fmt0(SHARE_MOVE_PP) + " pp or more versus " + prev + ".",
                !comparable ? "MONITORING" : eroding.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? eroding.size() + " molecules" : null, comparable ? null : needPrev,
                "Share lost to competitors is hard to win back once contracts move.",
                "Find out which competitor gained and why (price, supply, new contract).",
                items(eroding, MAX_ITEMS, r -> signedPp(r.shareChangePp()) + " to " + pct1(r.sharePct()))));

        List<Item> entrants = new ArrayList<>();
        int entrantCount = 0;
        if (comparable) {
            record E(Mol m, long c, double share) {}
            List<E> es = new ArrayList<>();
            for (Mol m : mols.values()) {
                if (m.share(client, false) <= 0) continue;
                for (Long c : m.corp().keySet()) {
                    if (c != client && m.corp().get(c)[1] <= 0 && m.share(c, false) >= MIN_COMPETITOR_SHARE) es.add(new E(m, c, m.share(c, false)));
                }
            }
            es.sort(Comparator.comparingDouble(E::share).reversed());
            entrantCount = es.size();
            es.stream().limit(MAX_ITEMS).forEach(e -> entrants.add(new Item(e.m().id(), e.m().name(),
                    e.m().names().get(e.c()) + " entered with " + pct1(e.share()) + " share")));
        }
        cards.add(card("emerging-competitors", "RISK", "Emerging competitors",
                "New companies entering molecules where Strides sells.",
                "A company with no sales in " + prev + " and at least " + fmt0(MIN_COMPETITOR_SHARE) + "% share in " + cur + ".",
                !comparable ? "MONITORING" : entrantCount == 0 ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? entrantCount + " new entrants" : null, comparable ? null : needPrev,
                "New entrants usually win volume by undercutting price.",
                "Monitor entrant pricing and protect key contracts.", entrants));

        List<FamilyRow> priceDrop = comparable ? present.stream().filter(r -> r.priceChangePct() != null && r.priceChangePct() <= PRICE_DROP_PCT)
                .sorted(Comparator.comparingDouble(FamilyRow::priceChangePct)).toList() : List.of();
        cards.add(card("price-erosion", "RISK", "Price erosion",
                "Molecules where the market price per unit is falling fast.",
                "Market price per unit down " + fmt0(-PRICE_DROP_PCT) + "% or more versus " + prev + ", in Strides molecules.",
                !comparable ? "MONITORING" : priceDrop.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? priceDrop.size() + " molecules" : null,
                comparable && k.priceChangePct() != null ? "Market-wide price per unit " + signedPct(k.priceChangePct()) + "." : needPrev,
                "Falling prices shrink revenue and margin even when volume is held.",
                "Review cost position and contract pricing in these molecules.",
                items(priceDrop, MAX_ITEMS, r -> "price per unit " + signedPct(r.priceChangePct()))));

        boolean concentrated = top1 >= TOP1_CONCENTRATION_PCT || top5 >= TOP5_CONCENTRATION_PCT;
        cards.add(card("dependency", "RISK", "Revenue concentration and product dependency",
                "Dependence on a small number of molecules.",
                "Largest molecule at least " + fmt0(TOP1_CONCENTRATION_PCT) + "% of Strides sales, or top 5 at least " + fmt0(TOP5_CONCENTRATION_PCT) + "%.",
                bySales.isEmpty() ? "MONITORING" : concentrated ? "TRIGGERED" : "NOT_TRIGGERED",
                bySales.isEmpty() ? null : "Top molecule " + pct1(top1) + " · top 5 " + pct1(top5), null,
                "A problem in one large molecule (entrant, supply issue, price drop) hits total revenue.",
                "Keep contingency plans and supply security for the largest molecules.",
                items(bySales, 5, r -> pct1(r.clientSales() / stridesTotal * 100) + " of Strides sales")));

        List<Item> pressure = new ArrayList<>();
        int pressureCount = 0;
        if (comparable) {
            for (Mol m : mols.values().stream().sorted(Comparator.comparingDouble(Mol::market).reversed()).toList()) {
                if (m.share(client, false) <= 0) continue;
                long now = m.corp().values().stream().filter(v -> v[0] > 0).count();
                long before = m.corp().values().stream().filter(v -> v[1] > 0).count();
                if (now > before) {
                    pressureCount++;
                    if (pressure.size() < MAX_ITEMS) pressure.add(new Item(m.id(), m.name(), before + " → " + now + " companies"));
                }
            }
        }
        cards.add(card("competitive-pressure", "RISK", "Increasing competitive pressure",
                "Molecules where the number of companies selling is rising.",
                "More companies with sales in " + cur + " than in " + prev + ", in Strides molecules.",
                !comparable ? "MONITORING" : pressureCount == 0 ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? pressureCount + " molecules" : null, comparable ? null : needPrev,
                "More suppliers mean more price competition and harder contract renewals.",
                "Watch pricing and share in these molecules each period.", pressure));

        List<FamilyRow> contracting = comparable ? present.stream().filter(r -> r.marketGrowthPct() != null && r.marketGrowthPct() <= CONTRACTION_PCT)
                .sorted(Comparator.comparingDouble(FamilyRow::clientSales).reversed()).toList() : List.of();
        cards.add(card("contraction", "RISK", "Market contraction",
                "Strides molecules whose total market is shrinking.",
                "Market value down " + fmt0(-CONTRACTION_PCT) + "% or more versus " + prev + ".",
                !comparable ? "MONITORING" : contracting.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? contracting.size() + " molecules · " + money(contracting.stream().mapToDouble(FamilyRow::clientSales).sum()) + " Strides sales" : null,
                comparable && k.marketGrowthPct() != null ? "Total market " + signedPct(k.marketGrowthPct()) + "." : needPrev,
                "Revenue in shrinking markets falls even when share is held.",
                "Plan replacements for revenue in shrinking molecules.",
                items(contracting, MAX_ITEMS, r -> "market " + signedPct(r.marketGrowthPct()) + " · Strides " + money(r.clientSales()))));

        List<Item> threats = new ArrayList<>();
        int threatCount = 0;
        for (Mol m : mols.values().stream().sorted(Comparator.comparingDouble(Mol::market).reversed()).toList()) {
            List<Long> now = m.ranked(false);
            boolean leadsNow = !now.isEmpty() && now.get(0) == client;
            boolean ledBefore = comparable && !m.ranked(true).isEmpty() && m.ranked(true).get(0) == client;
            String detail = null;
            if (leadsNow && now.size() > 1) {
                double gap = m.share(client, false) - m.share(now.get(1), false);
                if (gap <= LEADERSHIP_GAP_PP) detail = "lead of only " + fmt1(gap) + " pp over " + m.names().get(now.get(1));
            } else if (!leadsNow && ledBefore && !now.isEmpty()) {
                detail = "leadership lost to " + m.names().get(now.get(0));
            }
            if (detail != null) {
                threatCount++;
                if (threats.size() < MAX_ITEMS) threats.add(new Item(m.id(), m.name(), detail));
            }
        }
        cards.add(card("leadership-threats", "RISK", "Leadership threats",
                "Molecules where Strides leads by a thin margin or has lost the lead.",
                "Strides #1 with a lead of " + fmt0(LEADERSHIP_GAP_PP) + " pp or less over #2, or #1 in " + prev + " but not in " + cur + ".",
                present.isEmpty() ? "MONITORING" : threatCount == 0 ? "NOT_TRIGGERED" : "TRIGGERED",
                present.isEmpty() ? null : threatCount + " molecules", null,
                "Losing leadership can mean losing preferred-supplier status.",
                "Defend these positions with supply reliability and contract renewals.", threats));

        List<FamilyRow> under = comparable ? present.stream().filter(r -> r.marketGrowthPct() != null && r.marketGrowthPct() > 0
                && r.clientGrowthPct() != null && r.clientGrowthPct() < r.marketGrowthPct() && r.shareChangePp() != null && r.shareChangePp() < 0)
                .sorted(Comparator.comparingDouble(FamilyRow::marketSales).reversed()).toList() : List.of();
        cards.add(card("underperformance", "RISK", "Underperformance in growing markets",
                "Growing markets where Strides is growing slower than the market.",
                "Market growth above 0%, Strides growth below market growth and Strides share falling.",
                !comparable ? "MONITORING" : under.isEmpty() ? "NOT_TRIGGERED" : "TRIGGERED",
                comparable ? under.size() + " molecules" : null, comparable ? null : needPrev,
                "Strides is missing growth that competitors are capturing.",
                "Check supply, pricing and contract coverage in these molecules.",
                items(under, MAX_ITEMS, r -> "market " + signedPct(r.marketGrowthPct()) + " · Strides " + signedPct(r.clientGrowthPct()))));

        // A card without the data it needs is a monitoring area: no figure, no list, no conclusion.
        String why = empty ? "No sales for the selected filters and period." : null;
        cards = cards.stream().map(c -> {
            if (empty) return new Card(c.id(), c.category(), c.title(), c.description(), c.rule(), "MONITORING", null, why,
                    c.implication(), c.action(), List.of());
            if (!"MONITORING".equals(c.status())) return c;
            String note = needPrev.equals(c.metricNote()) ? needPrev
                    : k.clientSales() <= 0 ? "Strides has no sales in the selected filters, so this cannot be calculated."
                    : c.metricNote();
            return new Card(c.id(), c.category(), c.title(), c.description(), c.rule(), "MONITORING", null, note,
                    c.implication(), c.action(), List.of());
        }).collect(Collectors.toCollection(ArrayList::new));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("empty", empty);
        out.put("periodLabel", cur);
        out.put("previousLabel", prev);
        out.put("comparable", comparable);
        out.put("basis", "Value (US$)");
        out.put("cards", cards);
        out.put("counts", cards.stream().collect(Collectors.groupingBy(Card::category, LinkedHashMap::new, Collectors.counting())));
        return out;
    }

    private Map<Long, Mol> molecules(MarketFilter f, int y, int py) {
        Map<Long, Mol> out = new HashMap<>();
        for (Row r : cube.annual(f, Dim.FAMILY, Dim.CORPORATION)) {
            Long fam = r.id(Dim.FAMILY);
            Mol m = out.computeIfAbsent(fam, k -> new Mol(fam, r.label(Dim.FAMILY), 0, 0, new HashMap<>(), new HashMap<>()));
            double a = r.sales(y), b = r.sales(py);
            m.corp().merge(r.id(Dim.CORPORATION), new double[]{a, b}, (x, z) -> new double[]{x[0] + z[0], x[1] + z[1]});
            m.names().put(r.id(Dim.CORPORATION), r.label(Dim.CORPORATION));
            out.put(fam, new Mol(fam, m.name(), m.market() + a, m.marketPrev() + b, m.corp(), m.names()));
        }
        return out;
    }

    private static Card card(String id, String cat, String title, String desc, String rule, String status, String metric,
                             String note, String implication, String action, List<Item> items) {
        return new Card(id, cat, title, desc, rule, status, metric, note, implication, action, items);
    }

    private static List<Item> items(List<FamilyRow> rows, int n, Function<FamilyRow, String> detail) {
        return rows.stream().limit(n).map(r -> new Item(r.id(), r.name(), detail.apply(r))).toList();
    }

    static String money(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.US, "$%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.US, "$%.1fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.US, "$%.0fK", v / 1e3);
        return String.format(Locale.US, "$%.0f", v);
    }

    static String pct1(Double v) {
        return v == null ? "–" : String.format(Locale.US, "%.1f%%", v);
    }

    static String signedPct(Double v) {
        return v == null ? "–" : String.format(Locale.US, "%+.1f%%", v);
    }

    static String signedPp(Double v) {
        return v == null ? "–" : String.format(Locale.US, "%+.1f pp", v);
    }

    static String fmt1(double v) {
        return String.format(Locale.US, "%.1f", v);
    }

    static String fmt0(double v) {
        return String.format(Locale.US, "%.0f", v);
    }
}
