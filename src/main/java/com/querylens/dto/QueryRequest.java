package com.querylens.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Request DTO for the query analysis endpoint.
 *
 * @author Ganga Lova Raju Yerikireddy
 */
@Data
public class QueryRequest {

    @NotBlank(message = "SQL query cannot be blank")
    @Size(max = 10_000, message = "Query exceeds maximum allowed length")
    private String sql;

    /** If true, runs EXPLAIN only (no query execution). Default: true */
    private boolean explain = true;

    /**
     * If true, runs EXPLAIN ANALYZE — actually executes the query.
     * Use with caution on large tables.
     */
    private boolean analyze = false;
}
