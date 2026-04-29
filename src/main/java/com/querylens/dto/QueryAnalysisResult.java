package com.querylens.dto;

import lombok.*;
import java.util.List;

/**
 * Full analysis result returned to the frontend.
 *
 * @author Ganga Lova Raju Yerikireddy
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QueryAnalysisResult {

    // ─── Input ───────────────────────────────────────────────
    private String originalQuery;

    // ─── EXPLAIN output ──────────────────────────────────────
    private String explainOutput;

    // ─── Plan summary ────────────────────────────────────────
    private String planType;
    private double estimatedCost;
    private long executionTimeMs;

    // ─── Scan flags ──────────────────────────────────────────
    private boolean hasSeqScan;
    private boolean hasIndexScan;
    private boolean hasIndexOnlyScan;
    private boolean hasNestedLoop;
    private boolean hasHashJoin;
    private boolean hasMergeJoin;
    private boolean hasBitmapHeapScan;

    // ─── Analysis results ────────────────────────────────────
    private List<String> warnings;
    private List<String> suggestions;

    // ─── Metadata ────────────────────────────────────────────
    private int joinCount;
    private boolean hasSelectStar;
    private boolean hasLeadingWildcardLike;
    private boolean hasOrCondition;
    private boolean hasMissingWhereOrLimit;
}
