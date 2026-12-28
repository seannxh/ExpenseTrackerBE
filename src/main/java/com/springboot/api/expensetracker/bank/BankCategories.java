package com.springboot.api.expensetracker.bank;

import java.util.Map;
import java.util.Set;

/** Translates Plaid's categories into ours, and decides what counts as spending. */
final class BankCategories {

    /** Money moving between the user's own accounts, or coming in. Counting it would inflate their spending. */
    private static final Set<String> NOT_SPENDING = Set.of("INCOME", "TRANSFER_IN", "TRANSFER_OUT", "LOAN_DISBURSEMENTS");
    private static final String CARD_PAYMENT = "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT";

    private static final Map<String, String> DETAILED = Map.ofEntries(
            Map.entry("FOOD_AND_DRINK_GROCERIES", "Groceries"),
            Map.entry("TRANSPORTATION_GAS", "Gas"),
            Map.entry("TRANSPORTATION_PUBLIC_TRANSIT", "Public Transit"),
            Map.entry("RENT_AND_UTILITIES_RENT", "Rent"),
            Map.entry("RENT_AND_UTILITIES_INTERNET_AND_CABLE", "Internet"),
            Map.entry("RENT_AND_UTILITIES_TELEPHONE", "Phone"),
            Map.entry("GENERAL_MERCHANDISE_CLOTHING_AND_ACCESSORIES", "Clothing"),
            Map.entry("GENERAL_MERCHANDISE_PET_SUPPLIES", "Pets"),
            Map.entry("GENERAL_MERCHANDISE_GIFTS_AND_NOVELTIES", "Gifts"),
            Map.entry("GENERAL_SERVICES_INSURANCE", "Insurance"),
            Map.entry("GENERAL_SERVICES_AUTOMOTIVE", "Car Maintenance"),
            Map.entry("GENERAL_SERVICES_CHILDCARE", "Childcare"),
            Map.entry("GENERAL_SERVICES_EDUCATION", "Education"),
            Map.entry("MEDICAL_VETERINARY_SERVICES", "Pets"),
            Map.entry("PERSONAL_CARE_GYMS_AND_FITNESS_CENTERS", "Gym"),
            Map.entry("LOAN_PAYMENTS_MORTGAGE_PAYMENT", "Mortgage"),
            Map.entry("LOAN_PAYMENTS_STUDENT_LOAN_PAYMENT", "Student Loan"),
            Map.entry("GOVERNMENT_AND_NON_PROFIT_DONATIONS", "Charity"),
            Map.entry("GOVERNMENT_AND_NON_PROFIT_TAX_PAYMENT", "Taxes"));

    private static final Map<String, String> PRIMARY = Map.of(
            "FOOD_AND_DRINK", "Dining Out", "TRANSPORTATION", "Transport", "TRAVEL", "Travel",
            "ENTERTAINMENT", "Entertainment", "MEDICAL", "Healthcare", "PERSONAL_CARE", "Personal Care",
            "HOME_IMPROVEMENT", "Home Maintenance", "RENT_AND_UTILITIES", "Utilities");

    private BankCategories() {
    }

    static boolean isSpending(PlaidClient.Transaction t) {
        return t.amount().signum() > 0 && isPurchaseActivity(t);
    }

    /** Money received: pay, interest and the like. Plaid shows it as a negative amount. */
    static boolean isIncome(PlaidClient.Transaction t) {
        return t.amount().signum() < 0 && "INCOME".equals(t.primary());
    }

    static String incomeCategoryOf(PlaidClient.Transaction t) {
        return switch (t.detailed() == null ? "" : t.detailed()) {
            case "INCOME_WAGES" -> "Paycheck";
            case "INCOME_INTEREST_EARNED", "INCOME_DIVIDENDS" -> "Interest";
            default -> "Other Income";
        };
    }

    /** Plaid shows money coming back as a negative amount. From a store, not a paycheck or transfer, it's a refund. */
    static boolean isRefund(PlaidClient.Transaction t) {
        return t.amount().signum() < 0 && isPurchaseActivity(t);
    }

    private static boolean isPurchaseActivity(PlaidClient.Transaction t) {
        return !NOT_SPENDING.contains(t.primary()) && !CARD_PAYMENT.equals(t.detailed());
    }

    static String categoryOf(PlaidClient.Transaction t) {
        return DETAILED.getOrDefault(t.detailed(), PRIMARY.getOrDefault(t.primary(), "Other"));
    }
}
