package com.technoboost.controller;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

final class Downloads {
    static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    static ResponseEntity<byte[]> xlsx(String name, byte[] body) {
        String stamped = name.replace(".xlsx", "_" + java.time.LocalDate.now() + ".xlsx");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(stamped).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(XLSX).body(body);
    }

    private Downloads() {
    }
}
