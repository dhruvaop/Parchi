package com.parchiflow.insights;

import com.parchiflow.insights.InsightsDtos.InsightsResponse;
import com.parchiflow.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Basic reporting. Shop id comes from the JWT, never from the query. */
@RestController
@RequestMapping("/api/insights")
public class InsightsController {
    private final InsightsService insights;

    public InsightsController(InsightsService insights) {
        this.insights = insights;
    }

    @GetMapping
    public InsightsResponse summary(@AuthenticationPrincipal AuthUser me, @RequestParam(defaultValue = "7") int windowDays) {
        return insights.summary(me, windowDays);
    }
}
