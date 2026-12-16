package com.parchiflow.pub;

import com.parchiflow.pub.PublicDtos.CreateGuestParchiRequest;
import com.parchiflow.pub.PublicDtos.GuestParchiCreated;
import com.parchiflow.pub.PublicDtos.GuestParchiView;
import com.parchiflow.pub.PublicDtos.PublicShop;
import com.parchiflow.security.CustomerPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Zero-login customer endpoints. Exactly four routes; each is listed explicitly in SecurityConfig. */
@RestController
@RequestMapping("/api/public")
public class PublicController {

    private final PublicService service;
    private final com.parchiflow.parser.ParseService parse;

    public PublicController(PublicService service, com.parchiflow.parser.ParseService parse) {
        this.service = service;
        this.parse = parse;
    }

    /** Deterministic shorthand parse preview against the shop's active rate card. Rate-limited (per IP + per shop). */
    @PostMapping("/shops/{slug}/parchis/parse")
    public com.parchiflow.parser.ParseDtos.ParseParchiResponse parse(@PathVariable String slug,
                                                                     @Valid @RequestBody com.parchiflow.parser.ParseDtos.ParseParchiRequest body) {
        return parse.parse(service.shopId(slug), body.rawText());
    }

    @GetMapping({"/shops/{slug}", "/shops/{slug}/catalog"})
    public PublicShop shop(@PathVariable String slug) {
        return service.shop(slug);
    }

    @PostMapping("/shops/{slug}/parchis")
    @ResponseStatus(HttpStatus.CREATED)
    public GuestParchiCreated submit(@PathVariable String slug, @Valid @RequestBody CreateGuestParchiRequest body, HttpServletRequest req) {
        return service.submit(slug, body, req.getRemoteAddr(), customerId());
    }

    /** A customer access token links the parchi. A guest, or a shopkeeper token, stays unlinked. */
    private static Long customerId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomerPrincipal c) return c.userId();
        return null;
    }

    /** Token is read from a header only (never the URL). Missing/wrong token and unknown id are the same 404. */
    @GetMapping("/parchis/{id}")
    public GuestParchiView read(@PathVariable long id, @RequestHeader(name = "X-Parchi-Token", required = false) String token) {
        return service.read(id, token);
    }

    /** Spec path: the shop slug and the guest token are checked together. */
    @GetMapping("/shops/{slug}/parchis/{id}")
    public GuestParchiView readInShop(@PathVariable String slug, @PathVariable long id,
                                      @RequestHeader(name = "X-Parchi-Token", required = false) String token) {
        return service.readInShop(slug, id, token);
    }
}
