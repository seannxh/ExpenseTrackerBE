package com.springboot.api.expensetracker.dto;

import java.math.BigDecimal;

/**
 * Totals for everything a filter matches, not just one page. netSpent counts expenses and takes refunds off; income
 * is money received, so it is left out of netSpent and given on its own.
 */
public record ExpenseTotals(long count, BigDecimal netSpent, BigDecimal income) {
}
