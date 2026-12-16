package com.parchiflow.auth;

import com.parchiflow.auth.AuthDtos.CustomerParchi;
import com.parchiflow.security.CustomerPrincipal;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Customer routes. The id comes from the JWT, never from the query. */
@RestController
@RequestMapping("/api/customer")
public class CustomerController {
    private final CustomerService customers;

    public CustomerController(CustomerService customers) {
        this.customers = customers;
    }

    @GetMapping("/parchis")
    public List<CustomerParchi> mine(@AuthenticationPrincipal CustomerPrincipal me) {
        return customers.myParchis(me);
    }
}
