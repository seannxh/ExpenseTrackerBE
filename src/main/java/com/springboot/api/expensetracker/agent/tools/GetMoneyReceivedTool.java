package com.springboot.api.expensetracker.agent.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.dto.DepositDto;
import com.springboot.api.expensetracker.service.DepositService;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Totals pay, deposits and interest for a date range. Read-only. */
@Component
public class GetMoneyReceivedTool implements AgentTool {

    static final String NAME = "get_money_received";
    static final int MAX_ROWS = 50;

    private final DepositService deposits;
    private final ObjectMapper objectMapper;

    public GetMoneyReceivedTool(DepositService deposits, ObjectMapper objectMapper) {
        this.deposits = deposits;
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Map<String, Object> definition() {
        return ToolSchema.function(NAME,
                "Get money the user received (pay, deposits, interest) for a date range. Transfers and store refunds are not included.",
                ToolSchema.dateRangeProperties(), List.of());
    }

    @Override
    public ToolResult execute(JsonNode args, ToolContext context) throws Exception {
        LocalDate start = ToolArguments.optionalDate(args, "start_date");
        LocalDate end = ToolArguments.optionalDate(args, "end_date");
        ToolArguments.requireOrderedRange(start, end);
        List<DepositDto> rows = deposits.between(start, end, context.userEmail());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total_received", rows.stream().map(DepositDto::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        out.put("count", rows.size());
        out.put("latest", rows.stream().limit(MAX_ROWS).map(d -> Map.of("title", d.title(), "amount", d.amount(),
                "kind", d.kind(), "date", d.date().toString())).toList());
        return ToolResult.citing(objectMapper.writeValueAsString(out), List.of());
    }
}
