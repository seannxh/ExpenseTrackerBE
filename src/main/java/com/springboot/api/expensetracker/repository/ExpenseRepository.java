package com.springboot.api.expensetracker.repository;

import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.UserModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface ExpenseRepository extends JpaRepository<ExpenseModel, Long>, JpaSpecificationExecutor<ExpenseModel> {

    /** A row's effect on spending: expenses add, refunds take away. Income rows are filtered out by SPENDING_ROWS. */
    String NET_AMOUNT = "case when e.kind = com.springboot.api.expensetracker.model.EntryKind.REFUND "
            + "then -e.amount else e.amount end";

    /** Expenses and refunds. Income is money received, so it never changes what was spent. */
    String SPENDING_ROWS = "(e.kind is null or e.kind <> com.springboot.api.expensetracker.model.EntryKind.INCOME)";

    List<ExpenseModel> findByUser(UserModel user);

    List<ExpenseModel> findByUserAndDateBetween(UserModel user, LocalDate start, LocalDate end);

    /** Ownership-scoped lookup: another user's id simply is not found. */
    Optional<ExpenseModel> findByIdAndUser(Long id, UserModel user);

    @Transactional
    @Modifying
    @Query("delete from ExpenseModel e where e.user = :user")
    void deleteByUser(@Param("user") UserModel user);

    /** Counts expenses only. Refunds and income are money coming in, not purchases. */
    @Query("select count(e) from ExpenseModel e where e.user = :user and e.date between :start and :end "
            + "and (e.kind is null or e.kind = com.springboot.api.expensetracker.model.EntryKind.EXPENSE)")
    long countExpenses(@Param("user") UserModel user,
                       @Param("start") LocalDate start,
                       @Param("end") LocalDate end);

    /** Rows of [category, net total], largest first. Refunds are taken off their own category. */
    @Query("select e.category, sum(" + NET_AMOUNT + ") from ExpenseModel e "
            + "where e.user = :user and e.date between :start and :end and " + SPENDING_ROWS + " "
            + "group by e.category order by sum(" + NET_AMOUNT + ") desc")
    List<Object[]> sumByCategory(@Param("user") UserModel user,
                                 @Param("start") LocalDate start,
                                 @Param("end") LocalDate end);

    /** Total money received in the range. */
    @Query("select coalesce(sum(e.amount), 0) from ExpenseModel e where e.user = :user and e.date between :start and :end "
            + "and e.kind = com.springboot.api.expensetracker.model.EntryKind.INCOME")
    BigDecimal sumIncome(@Param("user") UserModel user,
                     @Param("start") LocalDate start,
                     @Param("end") LocalDate end);

    Optional<ExpenseModel> findByUserAndBankTransactionId(UserModel user, String bankTransactionId);

    @Query("select e.bankTransactionId from ExpenseModel e where e.user = :user and e.bankTransactionId is not null")
    Set<String> bankTransactionIds(@Param("user") UserModel user);

    List<ExpenseModel> findByUserAndBankTransactionIdIsNullAndDateBetween(UserModel user, LocalDate start, LocalDate end);

    /** Rows of [title, category] for spending, oldest first. */
    @Query("select e.title, e.category from ExpenseModel e where e.user = :user and " + SPENDING_ROWS + " order by e.date, e.id")
    List<Object[]> titlesAndCategories(@Param("user") UserModel user);

    @Query("select e.id from ExpenseModel e where e.user = :user and e.date between :start and :end "
            + "and (:category is null or lower(e.category) = :category) order by e.date desc, e.id desc")
    List<Long> findIds(@Param("user") UserModel user,
                       @Param("start") LocalDate start,
                       @Param("end") LocalDate end,
                       @Param("category") String category);

    /** Rows of [year, month, net total]. */
    @Query("select year(e.date), month(e.date), sum(" + NET_AMOUNT + ") from ExpenseModel e "
            + "where e.user = :user and e.date between :start and :end and " + SPENDING_ROWS + " "
            + "group by year(e.date), month(e.date)")
    List<Object[]> sumByMonth(@Param("user") UserModel user,
                              @Param("start") LocalDate start,
                              @Param("end") LocalDate end);
}
