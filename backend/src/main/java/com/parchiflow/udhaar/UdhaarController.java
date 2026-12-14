package com.parchiflow.udhaar;

import com.parchiflow.security.AuthUser;
import com.parchiflow.udhaar.UdhaarDtos.CreateUdhaarRequest;
import com.parchiflow.udhaar.UdhaarDtos.SettleUdhaarRequest;
import com.parchiflow.udhaar.UdhaarDtos.UdhaarEntry;
import com.parchiflow.udhaar.UdhaarDtos.UdhaarLedger;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/udhaar")
public class UdhaarController {
    private final UdhaarService service;

    public UdhaarController(UdhaarService service) {
        this.service = service;
    }

    @GetMapping
    public UdhaarLedger list(@AuthenticationPrincipal AuthUser me, @RequestParam(required = false) String customerRef,
                             @RequestParam(required = false) String status) {
        return service.ledger(me, customerRef, status);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UdhaarEntry create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody CreateUdhaarRequest body, HttpServletRequest req) {
        return service.debit(me, body, req.getRemoteAddr());
    }

    @PatchMapping("/{id}/settle")
    public UdhaarEntry settle(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody SettleUdhaarRequest body,
                              HttpServletRequest req) {
        return service.settle(me, id, body, req.getRemoteAddr());
    }
}
