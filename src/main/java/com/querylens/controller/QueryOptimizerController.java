package com.querylens.controller;

import com.querylens.dto.QueryAnalysisResult;
import com.querylens.dto.QueryRequest;
import com.querylens.service.QueryOptimizerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST controller for QueryLens API.
 *
 * @author Ganga Lova Raju Yerikireddy
 * @github https://github.com/gangalovaraju
 */
@RestController
@RequestMapping("/api/query")
@RequiredArgsConstructor
@CrossOrigin(origins = {"http://localhost:3000", "http://localhost:5173"})
@Tag(name = "Query Optimizer", description = "PostgreSQL EXPLAIN analysis and optimization suggestions")
public class QueryOptimizerController {

    private final QueryOptimizerService optimizerService;

    @PostMapping("/analyze")
    @Operation(
        summary = "Analyze a SQL query",
        description = "Runs EXPLAIN on a SELECT query and returns warnings, suggestions, scan types, and cost breakdown."
    )
    public ResponseEntity<QueryAnalysisResult> analyze(@Valid @RequestBody QueryRequest request) {
        return ResponseEntity.ok(optimizerService.analyze(request));
    }

    @GetMapping("/samples")
    @Operation(summary = "Get sample queries", description = "Returns realistic example queries for different optimization scenarios")
    public ResponseEntity<?> getSamples() {
        return ResponseEntity.ok(Map.of("samples", List.of(
            Map.of(
                "label", "Order lookup (no index on status)",
                "category", "Sequential Scan",
                "sql", "SELECT o.id, o.status, o.total_amount, u.email\nFROM orders o\nJOIN users u ON o.user_id = u.id\nWHERE o.status = 'PENDING'\nORDER BY o.created_at DESC\nLIMIT 50;"
            ),
            Map.of(
                "label", "Product search — leading wildcard LIKE",
                "category", "Full-Text Search",
                "sql", "SELECT id, name, price FROM products\nWHERE name LIKE '%wireless%'\n  AND status = 'ACTIVE';"
            ),
            Map.of(
                "label", "Multi-tenant aggregation",
                "category", "Large Aggregation",
                "sql", "SELECT tenant_id, COUNT(*), SUM(total_amount)\nFROM orders\nGROUP BY tenant_id\nORDER BY 2 DESC\nLIMIT 20;"
            ),
            Map.of(
                "label", "Property valuation — 5-way join",
                "category", "Multi-Table Join",
                "sql", "SELECT l.id, l.loan_amount, l.status,\n       p.address, o.full_name AS officer\nFROM loans l\nJOIN properties p ON l.property_id = p.id\nJOIN users o ON l.officer_id = o.id\nJOIN users a ON l.analyst_id = a.id\nJOIN users m ON l.manager_id = m.id\nWHERE l.tenant_id = 1 AND l.status = 'REVIEW'\nORDER BY l.created_at DESC;"
            ),
            Map.of(
                "label", "Jobs by date range (HVAC dispatcher)",
                "category", "Date Range",
                "sql", "SELECT j.id, j.job_type, j.scheduled_at, t.name\nFROM jobs j\nJOIN technicians t ON j.technician_id = t.id\nWHERE j.scheduled_at BETWEEN '2024-01-01' AND '2024-03-31'\n  AND j.status != 'CANCELLED'\nORDER BY j.scheduled_at;"
            )
        )));
    }

    @GetMapping("/health")
    @Operation(summary = "Service health", description = "Returns service status")
    public ResponseEntity<?> health() {
        return ResponseEntity.ok(Map.of(
            "status", "UP",
            "service", "QueryLens",
            "developer", "Ganga Lova Raju Yerikireddy",
            "github", "https://github.com/gangalovaraju"
        ));
    }
}
