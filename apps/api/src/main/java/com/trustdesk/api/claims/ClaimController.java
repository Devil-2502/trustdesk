package com.trustdesk.api.claims;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** Khai báo chứng nhận của công ty: SOC2, ISO27001, PCI_DSS. */
@RestController
@RequestMapping("/api/claims")
public class ClaimController {

    private final ClaimService service;

    public ClaimController(ClaimService service) {
        this.service = service;
    }

    @GetMapping
    public List<ClaimResponse> list() {
        return service.list();
    }

    @PutMapping("/{framework}")
    public ClaimResponse put(@PathVariable Framework framework, @Valid @RequestBody ClaimRequest request) {
        return service.put(framework, request);
    }

    @DeleteMapping("/{framework}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Framework framework) {
        service.delete(framework);
    }
}
