package com.technoboost.controller;

import com.technoboost.common.PageRequestParams;
import com.technoboost.common.XlsxWriter;
import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.PagedResponse;
import com.technoboost.market.ExplorerService;
import com.technoboost.market.ExplorerService.ExplorerQuery;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Tag(name = "Record explorer", description = "Row-level IQVIA records (transactions)")
@RestController
@RequestMapping("/api/v1/records")
@PreAuthorize(Roles.RECORDS)
@RequiredArgsConstructor
public class ExplorerController {

    private final ExplorerService explorer;

    private static ExplorerQuery query(MarketFilterParams f, String q, String lifecycle, String dq, Long manufacturer,
                                       Boolean clientOnly, Double minSales) {
        return new ExplorerQuery(f.toFilter(), q, lifecycle, dq, manufacturer, clientOnly, minSales);
    }

    @GetMapping
    public ApiResponse<PagedResponse<Map<String, Object>>> search(@ModelAttribute MarketFilterParams f,
            @RequestParam(required = false) String q, @RequestParam(required = false) String lifecycle,
            @RequestParam(required = false) String dq, @RequestParam(required = false) Long manufacturer,
            @RequestParam(required = false) Boolean clientOnly, @RequestParam(required = false) Double minSales,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort, @RequestParam(required = false) String dir) {
        return ApiResponse.success("OK", explorer.search(query(f, q, lifecycle, dq, manufacturer, clientOnly, minSales),
                PageRequestParams.of(page, size, sort, dir)));
    }

    @GetMapping("/columns")
    public ApiResponse<List<String>> columns() {
        return ApiResponse.success("OK", explorer.columns());
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> record(@PathVariable long id) {
        return ApiResponse.success("OK", explorer.record(id));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@ModelAttribute MarketFilterParams f,
            @RequestParam(required = false) String q, @RequestParam(required = false) String lifecycle,
            @RequestParam(required = false) String dq, @RequestParam(required = false) Long manufacturer,
            @RequestParam(required = false) Boolean clientOnly, @RequestParam(required = false) Double minSales) throws Exception {
        List<Map<String, Object>> rows = explorer.exportRows(query(f, q, lifecycle, dq, manufacturer, clientOnly, minSales), 50_000);
        List<XlsxWriter.Col> cols = new ArrayList<>();
        for (String c : explorer.columns()) {
            cols.add(c.startsWith("sales") ? XlsxWriter.Col.money(c, "Sales MAT " + c.substring(5))
                    : c.startsWith("units") ? XlsxWriter.Col.num(c, "Units MAT " + c.substring(5)) : XlsxWriter.Col.text(c, c));
        }
        try (XlsxWriter x = new XlsxWriter()) {
            byte[] b = x.sheet("Records", cols, rows).about("Rows", rows.size()).about("Search", q)
                    .about("Exported by", com.technoboost.common.CurrentUser.email())
                    .about("Exported at", java.time.LocalDateTime.now()).toBytes();
            return Downloads.xlsx("records.xlsx", b);
        }
    }
}
