package com.parchiflow.shop;

import com.parchiflow.security.AuthUser;
import com.parchiflow.shop.ShopPageDtos.Layout;
import com.parchiflow.shop.ShopPageDtos.PublicBlock;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ShopPageController {
    private final ShopPageService pages;

    public ShopPageController(ShopPageService pages) {
        this.pages = pages;
    }

    @GetMapping("/api/shop/page")
    public Layout mine(@AuthenticationPrincipal AuthUser me) {
        return pages.mine(me);
    }

    @PutMapping("/api/shop/page")
    public Layout replace(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody Layout body) {
        return pages.replace(me, body);
    }

    @GetMapping("/api/public/shops/{slug}/page")
    public List<PublicBlock> published(@PathVariable String slug) {
        return pages.published(slug);
    }
}
