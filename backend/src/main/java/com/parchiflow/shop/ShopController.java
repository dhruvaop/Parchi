package com.parchiflow.shop;

import com.parchiflow.auth.AuthDtos.ShopDto;
import com.parchiflow.security.AuthUser;
import com.parchiflow.shop.ShopDtos.UpdateShopRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own shop only. There is deliberately no {shopId} in the path: identity comes from the JWT -> DB. */
@RestController
@RequestMapping("/api/shop")
public class ShopController {

    private final ShopService shops;

    public ShopController(ShopService shops) {
        this.shops = shops;
    }

    @GetMapping({"", "/me"})
    public ShopDto get(@AuthenticationPrincipal AuthUser me) {
        return shops.getMine(me);
    }

    @RequestMapping(path = {"", "/me"}, method = {RequestMethod.PUT, RequestMethod.PATCH})
    public ShopDto update(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody UpdateShopRequest body, HttpServletRequest req) {
        return shops.updateMine(me, body, req.getRemoteAddr());
    }
}
