package com.parchiflow.ratecard;

import com.parchiflow.ratecard.RateCardDtos.RateCardItemDto;
import com.parchiflow.ratecard.RateCardDtos.RateCardItemRequest;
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

/** Shopkeeper rate card. The shop comes from the authenticated principal (JWT sub -> DB); never from the path or body. */
@RestController
@RequestMapping("/api/rate-card")
public class RateCardController {

    private final RateCardService service;

    public RateCardController(RateCardService service) {
        this.service = service;
    }

    @GetMapping
    public List<RateCardItemDto> list(@AuthenticationPrincipal AuthUser me,
                                      @RequestParam(required = false) String active,
                                      @RequestParam(required = false) Boolean inStock,
                                      @RequestParam(required = false) String q) {
        return service.list(me, active, inStock, q);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RateCardItemDto create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody RateCardItemRequest body, HttpServletRequest req) {
        return service.create(me, body, req.getRemoteAddr());
    }

    @PutMapping("/{id}")
    public RateCardItemDto update(@AuthenticationPrincipal AuthUser me, @PathVariable long id,
                                  @Valid @RequestBody RateCardItemRequest body, HttpServletRequest req) {
        return service.update(me, id, body, req.getRemoteAddr());
    }

    @PatchMapping("/{id}")
    public RateCardItemDto patch(@AuthenticationPrincipal AuthUser me, @PathVariable long id,
                                 @Valid @RequestBody RateCardDtos.RatePatchRequest body, HttpServletRequest req) {
        return service.patchRate(me, id, body, req.getRemoteAddr());
    }

    @GetMapping("/{id}/history")
    public List<RateCardDtos.RateHistoryEntry> history(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        return service.history(me, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthUser me, @PathVariable long id, HttpServletRequest req) {
        service.softDelete(me, id, req.getRemoteAddr());
    }
}
