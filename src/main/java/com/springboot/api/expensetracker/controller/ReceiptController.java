package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.agent.ReceiptScanner;
import com.springboot.api.expensetracker.dto.ReceiptScan;
import com.springboot.api.expensetracker.service.UserClock;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;

/** The image is held in memory for the scan and never stored. */
@RestController
@RequestMapping("/api/receipts")
public class ReceiptController {

    private final ReceiptScanner scanner;

    public ReceiptController(ReceiptScanner scanner) {
        this.scanner = scanner;
    }

    @PostMapping(value = "/scan", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ReceiptScan scan(@RequestParam("image") MultipartFile image,
                            @RequestParam(required = false) String timezone,
                            Authentication authentication) throws IOException {
        return scanner.scan(image.getBytes(), UserClock.today(timezone, Clock.systemDefaultZone()), authentication.getName());
    }
}
