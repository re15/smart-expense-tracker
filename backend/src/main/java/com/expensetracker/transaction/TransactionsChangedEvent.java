package com.expensetracker.transaction;

/** Published after a user's transactions change, so budgets can be re-checked once the data is committed. */
public record TransactionsChangedEvent(Long ownerId) {
}
