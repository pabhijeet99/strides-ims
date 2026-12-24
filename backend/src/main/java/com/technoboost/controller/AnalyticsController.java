package com.technoboost.controller;

import com.technoboost.dto.response.ApiResponse;
import com.technoboost.market.AnalyticsService;
import com.technoboost.market.CompetitiveService;
import com.technoboost.market.IntelligenceService;
import com.technoboost.market.MarketCube.Dim;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "Analytics", description = "Dashboards, portfolio, competitors, channels and market intelligence")
@RestController
@RequestMapping("/api/v1/analytics")
@PreAuthorize(Roles.ANALYTICS)
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analytics;
    private final IntelligenceService intelligence;
    private final CompetitiveService competitive;
    private final com.technoboost.market.NoPresenceService noPresence;
    private final com.technoboost.market.CompetitorInsightsService competitorInsights;
    private final com.technoboost.market.CompetitorProductService competitorProducts;

    @Operation(summary = "Competitor tab product hierarchy: molecule > strength > form > pack size > SKU, with opportunity scores")
    @GetMapping("/competition/products")
    public ApiResponse<Map<String, Object>> competitionProducts(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", competitorProducts.products(f.toFilter()));
    }

    @Operation(summary = "Competitor tab business insights: predefined cards with figures calculated from the data (no AI)")
    @GetMapping("/competition/business-insights")
    public ApiResponse<Map<String, Object>> competitionInsights(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", competitorInsights.insights(f.toFilter()));
    }

    @Operation(summary = "No presence SKUs: molecule x form x strength sold in the market but not by Strides (no AI)")
    @GetMapping("/no-presence")
    public ApiResponse<Map<String, Object>> noPresence(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", noPresence.noPresence(f.toFilter()));
    }

    @Operation(summary = "Competitor tab: Strides versus competitors, rule-based insights, opportunities and risks (no AI)")
    @GetMapping("/competition")
    public ApiResponse<Map<String, Object>> competition(@ModelAttribute MarketFilterParams f, @RequestParam(required = false) String basis) {
        return ApiResponse.success("OK", competitive.overview(f.toFilter(), CompetitiveService.Basis.of(basis)));
    }

    @Operation(summary = "Competitor tab: Strides versus one competitor (no AI)")
    @GetMapping("/competition/companies/{corporationId}")
    public ApiResponse<Map<String, Object>> competitionVersus(@PathVariable long corporationId, @ModelAttribute MarketFilterParams f,
                                                              @RequestParam(required = false) String basis) {
        return ApiResponse.success("OK", competitive.headToHead(corporationId, f.toFilter(), CompetitiveService.Basis.of(basis)));
    }

    @Operation(summary = "Competitor tab: molecule-level competitive analysis (no AI)")
    @GetMapping("/competition/molecules/{familyId}")
    public ApiResponse<Map<String, Object>> competitionMolecule(@PathVariable long familyId, @ModelAttribute MarketFilterParams f,
                                                                @RequestParam(required = false) String basis) {
        return ApiResponse.success("OK", competitive.molecule(familyId, f.toFilter(), CompetitiveService.Basis.of(basis)));
    }

    @Operation(summary = "Filter options and dataset information")
    @GetMapping("/filters")
    public ApiResponse<Map<String, Object>> filters() {
        return ApiResponse.success("OK", analytics.filterOptions());
    }

    @Operation(summary = "Executive dashboard (KPIs, trends, top families, competitors, channels)")
    @GetMapping("/dashboard")
    public ApiResponse<AnalyticsService.Dashboard> dashboard(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.dashboard(f.toFilter()));
    }

    @GetMapping("/kpis")
    public ApiResponse<AnalyticsService.Kpis> kpis(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.kpis(f.toFilter()));
    }

    @GetMapping("/trend/annual")
    public ApiResponse<List<AnalyticsService.TrendPoint>> annual(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.annualTrend(f.toFilter()));
    }

    @GetMapping("/trend/monthly")
    public ApiResponse<List<AnalyticsService.TrendPoint>> monthly(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.monthlyTrend(f.toFilter()));
    }

    @Operation(summary = "Breakdown by a dimension: FAMILY, CORPORATION, MANUFACTURER, CHANNEL, SUPER_CHANNEL, FORM, MOLECULE, MARKET_TYPE")
    @GetMapping("/breakdown/{dim}")
    public ApiResponse<List<AnalyticsService.NamedValue>> breakdown(@PathVariable String dim, @ModelAttribute MarketFilterParams f) {
        Dim d;
        try {
            d = Dim.valueOf(dim.toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException e) {
            throw new com.technoboost.exception.BadRequestException("Unknown dimension " + dim);
        }
        if (d == Dim.SKU) throw new com.technoboost.exception.BadRequestException("Use the record explorer for SKU level data");
        return ApiResponse.success("OK", analytics.breakdown(f.toFilter(), d));
    }

    @GetMapping("/lifecycle")
    public ApiResponse<Map<String, Long>> lifecycle(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.lifecycle(f.toFilter()));
    }

    @GetMapping("/portfolio")
    public ApiResponse<List<AnalyticsService.FamilyRow>> portfolio(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.portfolio(f.toFilter()));
    }

    @GetMapping("/portfolio/{familyId}")
    public ApiResponse<Map<String, Object>> family(@PathVariable long familyId, @ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.family(familyId, f.toFilter()));
    }

    @GetMapping("/corporations")
    public ApiResponse<List<AnalyticsService.CorporationRow>> corporations(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.corporations(f.toFilter()));
    }

    @GetMapping("/corporations/{id}")
    public ApiResponse<Map<String, Object>> corporation(@PathVariable long id, @ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.corporation(id, f.toFilter()));
    }

    @GetMapping("/channels")
    public ApiResponse<Map<String, Object>> channels(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", analytics.channels(f.toFilter()));
    }

    @Operation(summary = "4-4-5 calendar pattern detected in the monthly data")
    @GetMapping("/intelligence/calendar")
    public ApiResponse<Map<String, Object>> calendar(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", intelligence.calendarPattern(f.toFilter()));
    }

    @GetMapping("/intelligence/anomalies")
    public ApiResponse<List<IntelligenceService.Anomaly>> anomalies(@ModelAttribute MarketFilterParams f,
                                                                    @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.success("OK", intelligence.anomalies(f.toFilter(), Math.min(limit, 200)));
    }

    @GetMapping("/intelligence/forecast")
    public ApiResponse<IntelligenceService.Forecast> forecast(@ModelAttribute MarketFilterParams f,
                                                              @RequestParam(defaultValue = "false") boolean clientOnly,
                                                              @RequestParam(defaultValue = "6") int horizon) {
        return ApiResponse.success("OK", intelligence.forecast(f.toFilter(), clientOnly, Math.max(1, Math.min(horizon, 12))));
    }

    @GetMapping("/intelligence/risks")
    public ApiResponse<List<IntelligenceService.Risk>> risks(@ModelAttribute MarketFilterParams f) {
        return ApiResponse.success("OK", intelligence.risks(f.toFilter()));
    }

    @PreAuthorize(Roles.IMPORT_READ)
    @GetMapping("/data-quality")
    public ApiResponse<Map<String, Object>> dataQuality() {
        return ApiResponse.success("OK", intelligence.dataQuality());
    }
}
