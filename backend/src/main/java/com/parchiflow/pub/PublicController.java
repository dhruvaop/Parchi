package com.parchiflow.pub;

import com.parchiflow.pub.PublicDtos.CreateGuestParchiRequest;
import com.parchiflow.pub.PublicDtos.GuestParchiCreated;
import com.parchiflow.pub.PublicDtos.GuestParchiView;
import com.parchiflow.pub.PublicDtos.PublicShop;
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

/** Zero-login customer endpoints. Exactly three routes; each is listed explicitly in SecurityConfig. */
@RestController
@RequestMapping("/api/public")
public class PublicController {

    private final PublicService service;

    public PublicController(PublicService service) {
        this.service = service;
    }

    @GetMapping("/shops/{slug}")
    public PublicShop shop(@PathVariable String slug) {
        return service.shop(slug);
    }

    @PostMapping("/shops/{slug}/parchis")
    @ResponseStatus(HttpStatus.CREATED)
    public GuestParchiCreated submit(@PathVariable String slug, @Valid @RequestBody CreateGuestParchiRequest body, HttpServletRequest req) {
        return service.submit(slug, body, req.getRemoteAddr());
    }

    /** Token is read from a header only (never the URL). Missing/wrong token and unknown id are the same 404. */
    @GetMapping("/parchis/{id}")
    public GuestParchiView read(@PathVariable long id, @RequestHeader(name = "X-Parchi-Token", required = false) String token) {
        return service.read(id, token);
    }
}
