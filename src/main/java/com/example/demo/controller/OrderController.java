package com.example.demo.controller;

import com.example.demo.dto.CreateOrderRequest;
import com.example.demo.entity.AuditLog;
import com.example.demo.entity.Order;
import com.example.demo.service.AuditService;
import com.example.demo.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final AuditService auditService;

    /**
     * POST /api/v1/orders
     *
     * Propagation chain:
     *   OrderService.createOrder()          [REQUIRED]     → main transaction
     *   └── AuditService.log()              [REQUIRES_NEW] → own independent tx
     *   └── PaymentService.deductBalance()  [MANDATORY]    → joins main tx
     */
    @PostMapping
    public ResponseEntity<Order> createOrder(@RequestBody CreateOrderRequest request) {
        return ResponseEntity.ok(orderService.createOrder(request));
    }

    /**
     * POST /api/v1/orders/simulate-failure?fail=true
     *
     * Demonstrates REQUIRES_NEW:
     *   - Audit log is written immediately in its own tx
     *   - If fail=true, the main tx rolls back (order NOT saved)
     *   - But the audit log IS saved (different tx, already committed)
     */
    @PostMapping("/simulate-failure")
    public ResponseEntity<?> createOrderWithFailure(
            @RequestBody CreateOrderRequest request,
            @RequestParam(defaultValue = "false") boolean fail) {
        try {
            Order order = orderService.createOrderWithFailure(request, fail);
            return ResponseEntity.ok(order);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", e.getMessage(),
                    "note", "Check audit_logs table — the audit entry survived the rollback!"
            ));
        }
    }

    /**
     * POST /api/v1/orders/with-discount?discount=20.0
     *
     * Demonstrates NESTED propagation:
     *   - Order is created [REQUIRED]
     *   - Discount is applied [NESTED] — has its own savepoint
     *   - If discount fails, only rolls back to savepoint
     *   - Order is still committed successfully ✅
     */
    @PostMapping("/with-discount")
    public ResponseEntity<Order> createOrderWithDiscount(
            @RequestBody CreateOrderRequest request,
            @RequestParam(defaultValue = "10.0") Double discount) {
        return ResponseEntity.ok(orderService.createOrderWithDiscount(request, discount));
    }

    /**
     * GET /api/v1/orders/customer/{customerId}
     *
     * Demonstrates SUPPORTS:
     *   - Runs without a transaction when called standalone (this case)
     *   - Would join a transaction if called from a transactional method
     */
    @GetMapping("/customer/{customerId}")
    public ResponseEntity<List<Order>> getOrdersByCustomer(@PathVariable Long customerId) {
        return ResponseEntity.ok(orderService.getOrdersByCustomer(customerId));
    }

    /**
     * GET /api/v1/orders/{orderId}
     *
     * Demonstrates SUPPORTS (read-only, no tx needed standalone)
     */
    @GetMapping("/{orderId}")
    public ResponseEntity<Order> getOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.getOrderById(orderId));
    }

    /**
     * PUT /api/v1/orders/{orderId}/cancel
     *
     * Demonstrates REQUIRED:
     *   - Creates tx, cancels order, writes audit log [REQUIRES_NEW]
     */
    @PutMapping("/{orderId}/cancel")
    public ResponseEntity<Order> cancelOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.cancelOrder(orderId));
    }

    /**
     * GET /api/v1/orders/{orderId}/audit
     *
     * Demonstrates SUPPORTS — reads audit logs, joins tx if one exists
     */
    @GetMapping("/{orderId}/audit")
    public ResponseEntity<List<AuditLog>> getAuditLogs(@PathVariable Long orderId) {
        return ResponseEntity.ok(auditService.getAuditLogs("Order", orderId));
    }

    /**
     * GET /api/v1/orders/{orderId}/audit-report
     *
     * Demonstrates NOT_SUPPORTED — runs without any transaction
     * Suspends caller's tx if one exists
     */
    @GetMapping("/{orderId}/audit-report")
    public ResponseEntity<String> getAuditReport(@PathVariable Long orderId) {
        return ResponseEntity.ok(auditService.generateAuditReport("Order", orderId));
    }

    /**
     * GET /api/v1/orders/audit/all
     *
     * Demonstrates NEVER — throws if a transaction exists.
     * Safe to call from a non-transactional context (like this controller).
     */
    @GetMapping("/audit/all")
    public ResponseEntity<List<AuditLog>> getAllAuditLogs() {
        return ResponseEntity.ok(auditService.getAllAuditLogsNoTx());
    }
}
