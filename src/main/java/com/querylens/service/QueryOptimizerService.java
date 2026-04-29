package com.querylens.service;

import com.querylens.dto.QueryAnalysisResult;
import com.querylens.dto.QueryRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Core analysis engine for QueryLens.
 *
 * <p>Runs EXPLAIN (or EXPLAIN ANALYZE) on a given SELECT query,
 * parses the execution plan, and applies 20+ rule-based checks
 * to produce actionable warnings and suggestions.</p>
 *
 * <p>Key capabilities:
 * <ul>
 *   <li>Seq Scan detection → index recommendations</li>
 *   <li>Nested Loop without index → join index advice</li>
 *   <li>Leading wildcard LIKE → pg_trgm recommendation</li>
 *   <li>SELECT * → explicit column advice</li>
 *   <li>OR → UNION ALL rewrite suggestion</li>
 *   <li>High cost → CTE / materialized view advice</li>
 *   <li>Multi-tenant pattern detection</li>
 * </ul>
 * </p>
 *
 * @author Ganga Lova Raju Yerikireddy
 * @github https://github.com/gangalovaraju
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QueryOptimizerService {

    private final EntityManager entityManager;

    // Security: only SELECT queries allowed
    private static final String[] BLOCKED_KEYWORDS = {
        "DROP", "DELETE", "TRUNCATE", "INSERT", "UPDATE",
        "ALTER", "CREATE", "GRANT", "REVOKE", "EXECUTE", "CALL"
    };

    // Cost thresholds
    private static final double COST_HIGH    = 10_000.0;
    private static final double COST_MEDIUM  =  3_000.0;
    private static final int    JOIN_LIMIT   = 4;

    // ─────────────────────────────────────────────────────────
    //  Public API
    // ─────────────────────────────────────────────────────────

    public QueryAnalysisResult analyze(QueryRequest request) {
        String sql = request.getSql().trim();
        validateQuery(sql);

        long start = System.currentTimeMillis();
        String explainOutput = runExplain(sql, request.isAnalyze());
        long elapsed = System.currentTimeMillis() - start;

        return buildResult(sql, explainOutput, elapsed);
    }

    // ─────────────────────────────────────────────────────────
    //  EXPLAIN execution
    // ─────────────────────────────────────────────────────────

    private String runExplain(String sql, boolean analyze) {
        String prefix = analyze
                ? "EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT) "
                : "EXPLAIN (FORMAT TEXT) ";
        try {
            Query q = entityManager.createNativeQuery(prefix + sql);
            @SuppressWarnings("unchecked")
            List<String> rows = q.getResultList();
            return String.join("\n", rows);
        } catch (Exception e) {
            log.error("EXPLAIN failed for query: {}", e.getMessage());
            throw new RuntimeException("EXPLAIN failed: " + e.getMessage());
        }
    }

    // ─────────────────────────────────────────────────────────
    //  Result builder — 20+ rule engine
    // ─────────────────────────────────────────────────────────

    private QueryAnalysisResult buildResult(String sql, String explain, long elapsed) {
        List<String> warnings    = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();

        String upper = sql.toUpperCase();
        String explainUpper = explain.toUpperCase();

        // ── Plan node detection ──────────────────────────────
        boolean hasSeqScan        = explainUpper.contains("SEQ SCAN");
        boolean hasIndexScan      = explainUpper.contains("INDEX SCAN") || explainUpper.contains("INDEX ONLY SCAN");
        boolean hasIndexOnlyScan  = explainUpper.contains("INDEX ONLY SCAN");
        boolean hasNested         = explainUpper.contains("NESTED LOOP");
        boolean hasHash           = explainUpper.contains("HASH JOIN");
        boolean hasMerge          = explainUpper.contains("MERGE JOIN");
        boolean hasBitmap         = explainUpper.contains("BITMAP HEAP SCAN");

        // ── SQL pattern detection ────────────────────────────
        boolean hasSelectStar     = upper.contains("SELECT *") || upper.contains("SELECT\n*") || upper.contains("SELECT\r\n*");
        boolean hasLeadingLike    = upper.contains("LIKE '%") || upper.contains("ILIKE '%");
        boolean hasOr             = upper.contains(" OR ");
        boolean hasNoWhereOrLimit = !upper.contains("WHERE") && !upper.contains("LIMIT");
        int joinCount             = countOccurrences(upper, " JOIN ");

        double cost = extractMaxCost(explain);

        // ── RULES ────────────────────────────────────────────

        // Rule 1: Sequential scan
        if (hasSeqScan) {
            warnings.add("Sequential Scan detected — PostgreSQL is reading the entire table.");
            suggestions.add("Add an index on the column(s) used in your WHERE clause to enable an Index Scan.");
            suggestions.add("Run EXPLAIN ANALYZE to compare estimated vs actual row counts.");
        }

        // Rule 2: Index Only Scan — great!
        if (hasIndexOnlyScan) {
            suggestions.add("Index Only Scan is being used — this is optimal. The query is served entirely from the index without a heap fetch.");
        }

        // Rule 3: Hash Join — OK but check work_mem
        if (hasHash) {
            suggestions.add("Hash Join is used — efficient for large unsorted data sets. Ensure work_mem is adequate (default 4MB may be too low).");
        }

        // Rule 4: Merge Join
        if (hasMerge) {
            suggestions.add("Merge Join detected — both sides are pre-sorted. This is efficient when inputs are already ordered.");
        }

        // Rule 5: Nested Loop without Index Scan — dangerous
        if (hasNested && !hasIndexScan) {
            warnings.add("Nested Loop without Index support — risk of O(n²) complexity on large data sets.");
            suggestions.add("Add indexes on both sides of your JOIN columns (especially the FK column on the 'many' side).");
        }

        // Rule 6: Bitmap Heap Scan — moderate
        if (hasBitmap) {
            suggestions.add("Bitmap Heap Scan is being used — good for queries matching many rows. Consider a covering index to convert to Index Only Scan.");
        }

        // Rule 7: Very high cost
        if (cost > COST_HIGH) {
            warnings.add(String.format("Very high estimated cost (%.0f). This query will be slow on production-scale data.", cost));
            suggestions.add("Consider refactoring using CTEs (WITH clause) for better planner hints.");
            suggestions.add("Evaluate Materialized Views for frequently run expensive aggregations.");
        } else if (cost > COST_MEDIUM) {
            warnings.add(String.format("Elevated estimated cost (%.0f). Monitor this query as data grows.", cost));
        }

        // Rule 8: SELECT *
        if (hasSelectStar) {
            suggestions.add("Avoid SELECT * — specify only the columns you need to reduce I/O and improve index coverage.");
        }

        // Rule 9: Too many JOINs
        if (joinCount > JOIN_LIMIT) {
            warnings.add("More than " + JOIN_LIMIT + " JOINs detected — the query planner may pick a suboptimal join order.");
            suggestions.add("Consider restructuring into subqueries, CTEs, or temporary tables for complex join chains.");
        }

        // Rule 10: No WHERE or LIMIT
        if (hasNoWhereOrLimit) {
            warnings.add("No WHERE or LIMIT clause — this query may return all rows in the table.");
            suggestions.add("Add a LIMIT clause or a WHERE filter to prevent unbounded result sets.");
        }

        // Rule 11: OR conditions
        if (hasOr) {
            suggestions.add("OR conditions can prevent index use. Consider rewriting as UNION ALL for separate index seeks per branch.");
        }

        // Rule 12: Leading wildcard LIKE
        if (hasLeadingLike) {
            warnings.add("Leading wildcard LIKE '%...' prevents B-tree index use — full table scan required.");
            suggestions.add("Enable pg_trgm extension and create a GIN trigram index: CREATE INDEX ... USING gin(col gin_trgm_ops);");
            suggestions.add("Alternatively, use PostgreSQL full-text search (tsvector/tsquery) for better semantic matching.");
        }

        // Rule 13: DISTINCT — may indicate cartesian product
        if (upper.contains("DISTINCT") && joinCount > 1) {
            warnings.add("DISTINCT with multiple JOINs may indicate unintentional duplicates — check your join conditions.");
            suggestions.add("Verify JOIN predicates are complete. Use EXISTS or COUNT(*) tests to detect row multiplication.");
        }

        // Rule 14: Subquery in SELECT list (correlated subquery)
        if (upper.contains("SELECT") && countOccurrences(upper, "SELECT") > 1 && upper.contains("WHERE") && !upper.contains("WITH ")) {
            suggestions.add("Correlated subqueries in SELECT or WHERE can execute once per row. Consider rewriting as a JOIN or CTE.");
        }

        // Rule 15: ORDER BY without LIMIT
        if (upper.contains("ORDER BY") && !upper.contains("LIMIT")) {
            suggestions.add("ORDER BY without LIMIT forces a full sort of all matching rows. Add LIMIT to allow early termination.");
        }

        // Rule 16: GROUP BY with no index
        if (upper.contains("GROUP BY") && hasSeqScan) {
            suggestions.add("GROUP BY on an unindexed column requires sorting all rows. Create an index on the GROUP BY column.");
        }

        // Rule 17: NOT IN — possible NULL pitfall
        if (upper.contains("NOT IN")) {
            warnings.add("NOT IN can behave unexpectedly when the subquery returns NULLs. Prefer NOT EXISTS or LEFT JOIN ... IS NULL.");
        }

        // Rule 18: OFFSET pagination
        if (upper.contains("OFFSET")) {
            suggestions.add("OFFSET pagination becomes slow on large pages. Use keyset/cursor pagination: WHERE id > :last_id ORDER BY id LIMIT n.");
        }

        // Rule 19: Functions on indexed columns
        if (Pattern.compile("WHERE\\s+\\w+\\(\\w+\\)").matcher(upper).find()) {
            warnings.add("Function applied to a column in WHERE clause — this prevents index use on that column.");
            suggestions.add("Use expression indexes: CREATE INDEX ... ON table(function(column));");
        }

        // Rule 20: Multi-tenant pattern — tenant_id suggestion
        if ((upper.contains("TENANT_ID") || upper.contains("TENANTID")) && hasSeqScan) {
            suggestions.add("Multi-tenant query without tenant-leading index. Create a composite index starting with tenant_id: CREATE INDEX ON table(tenant_id, status, created_at DESC);");
        }

        // Rule 21: HAVING without GROUP BY
        if (upper.contains("HAVING") && !upper.contains("GROUP BY")) {
            warnings.add("HAVING clause without GROUP BY — this filters the entire result set as one group.");
        }

        // Rule 22: Cross join risk
        if (upper.contains("CROSS JOIN") || (upper.contains("FROM") && upper.contains(",") && !upper.contains("WHERE"))) {
            warnings.add("Possible Cartesian product (CROSS JOIN or comma-separated FROM without WHERE). This can produce huge result sets.");
        }

        if (suggestions.isEmpty()) {
            suggestions.add("No major issues detected. Query plan looks efficient!");
        }

        // ── Determine plan type ──────────────────────────────
        String planType;
        if (hasIndexOnlyScan)     planType = "Index Only Scan";
        else if (hasIndexScan)    planType = "Index Scan";
        else if (hasBitmap)       planType = "Bitmap Heap Scan";
        else if (hasSeqScan)      planType = "Sequential Scan";
        else                      planType = "Custom";

        return QueryAnalysisResult.builder()
                .originalQuery(sql)
                .explainOutput(explain)
                .estimatedCost(cost)
                .planType(planType)
                .suggestions(suggestions)
                .warnings(warnings)
                .hasSeqScan(hasSeqScan)
                .hasIndexScan(hasIndexScan)
                .hasIndexOnlyScan(hasIndexOnlyScan)
                .hasNestedLoop(hasNested)
                .hasHashJoin(hasHash)
                .hasMergeJoin(hasMerge)
                .hasBitmapHeapScan(hasBitmap)
                .joinCount(joinCount)
                .hasSelectStar(hasSelectStar)
                .hasLeadingWildcardLike(hasLeadingLike)
                .hasOrCondition(hasOr)
                .hasMissingWhereOrLimit(hasNoWhereOrLimit)
                .executionTimeMs(elapsed)
                .build();
    }

    // ─────────────────────────────────────────────────────────
    //  Helpers
    // ─────────────────────────────────────────────────────────

    /** Extracts the maximum total cost from the EXPLAIN output. */
    private double extractMaxCost(String explain) {
        // Matches: cost=0.00..35.50
        Pattern p = Pattern.compile("cost=\\d+\\.\\d+\\.\\.(\\d+\\.\\d+)");
        Matcher m = p.matcher(explain);
        double maxCost = 0;
        while (m.find()) {
            double c = Double.parseDouble(m.group(1));
            if (c > maxCost) maxCost = c;
        }
        return maxCost;
    }

    private int countOccurrences(String text, String word) {
        int count = 0, idx = 0;
        while ((idx = text.indexOf(word, idx)) != -1) { count++; idx += word.length(); }
        return count;
    }

    /** Validates that the query is a safe SELECT-only statement. */
    private void validateQuery(String sql) {
        String upper = sql.toUpperCase().trim();
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH")) {
            throw new IllegalArgumentException("Only SELECT (and CTE WITH) queries are supported.");
        }
        for (String kw : BLOCKED_KEYWORDS) {
            // Use word-boundary check to avoid false positives like "SELECTED"
            if (Pattern.compile("\\b" + kw + "\\b").matcher(upper).find()) {
                throw new IllegalArgumentException("Query contains disallowed keyword: " + kw);
            }
        }
    }
}
