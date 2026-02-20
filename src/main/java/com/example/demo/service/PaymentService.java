package com.example.demo.service;

import com.example.demo.entity.Customer;
import com.example.demo.repository.CustomerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final CustomerRepository customerRepository;

    /**
     * MANDATORY — must be called within an existing transaction.
     * Throws IllegalTransactionStateException if called standalone.
     *
     * Real use case: deducting balance is a critical DB operation
     * that should NEVER run outside of an order transaction.
     * This forces the caller (OrderService) to own the transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deductBalance(Long customerId, Double amount) {
        log.info("[MANDATORY] Deducting balance — MUST be called within an existing transaction");

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new RuntimeException("Customer not found: " + customerId));

        if (customer.getBalance() < amount) {
            throw new RuntimeException("Insufficient balance. Available: " + customer.getBalance() + ", Required: " + amount);
        }

        customer.setBalance(customer.getBalance() - amount);
        customerRepository.save(customer);

        log.info("[MANDATORY] Balance deducted successfully. New balance: {}", customer.getBalance());
    }

    /**
     * NESTED — runs inside a savepoint of the caller's transaction.
     * If this fails, only rolls back to the savepoint — NOT the whole outer transaction.
     *
     * Real use case: applying an optional discount.
     * If discount fails, the order can still be created without it.
     */
    @Transactional(propagation = Propagation.NESTED)
    public void applyDiscount(Long customerId, Double discountAmount) {
        log.info("[NESTED] Applying discount — savepoint created inside outer transaction");

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new RuntimeException("Customer not found: " + customerId));

        // Simulate: discount only applies if balance is above threshold
        if (customer.getBalance() < 100) {
            throw new RuntimeException("Discount not applicable — balance too low");
            // Only rolls back to savepoint, outer transaction continues
        }

        customer.setBalance(customer.getBalance() + discountAmount);
        customerRepository.save(customer);

        log.info("[NESTED] Discount applied. New balance: {}", customer.getBalance());
    }
}
