package com.parchiflow.parchi;

import com.parchiflow.parchi.ParchiDtos.ParchiDetail;
import com.parchiflow.parchi.ParchiDtos.ParchiSummary;
import com.parchiflow.parchi.ParchiDtos.ReconcileRequest;
import com.parchiflow.parser.ParseDtos.ParseParchiRequest;
import com.parchiflow.parser.ParseDtos.ParseParchiResponse;
import com.parchiflow.parser.ParseService;
import com.parchiflow.pub.PublicDtos.CreateGuestParchiRequest;
import com.parchiflow.pub.PublicService;
import com.parchiflow.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Shopkeeper parchis. Shop comes from the principal only. */
@RestController
@RequestMapping("/api/parchis")
public class ParchiController {
    private final ParchiService service;
    private final ParseService parse;
    private final PublicService orders;

    public ParchiController(ParchiService service, ParseService parse, PublicService orders) {
        this.service = service;
        this.parse = parse;
        this.orders = orders;
    }

    @GetMapping
    public List<ParchiSummary> list(@AuthenticationPrincipal AuthUser me, @RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.list(me, status, page, size);
    }

    @GetMapping("/{id}")
    public ParchiDetail detail(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        return service.detail(me, id);
    }

    /** Soft-delete. Another shop's id, an unknown id, and a second delete are the same 404. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthUser me, @PathVariable long id, HttpServletRequest req) {
        service.delete(me, id, req.getRemoteAddr());
    }

    /** Walk-in / quick-bill parchi (origin SHOP). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ParchiDetail create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody CreateGuestParchiRequest body, HttpServletRequest req) {
        long id = orders.submitForShop(me.shopId(), body, req.getRemoteAddr()).parchiId();
        return service.detail(me, id);
    }

    @PostMapping({"/parse", "/parse-shorthand"})
    public ParseParchiResponse parse(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody ParseParchiRequest body) {
        return parse.parse(me.shopId(), body.rawText());
    }

    @PostMapping("/{id}/cancel")
    public ParchiDetail cancel(@AuthenticationPrincipal AuthUser me, @PathVariable long id, HttpServletRequest req) {
        return service.cancel(me, id, req.getRemoteAddr());
    }

    @PutMapping("/{id}/reconcile")
    @PatchMapping("/{id}/reconcile")
    public ParchiDetail reconcile(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody ReconcileRequest body,
                                  HttpServletRequest req) {
        return service.reconcile(me, id, body, req.getRemoteAddr());
    }
}
