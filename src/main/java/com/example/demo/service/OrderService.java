package com.example.demo.service;

import com.example.demo.dto.CreateOrderRequest;
import com.example.demo.entity.Customer;
import com.example.demo.entity.Order;
import com.example.demo.entity.OrderItem;
import com.example.demo.repository.CustomerRepository;
import com.example.demo.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final PaymentService paymentService;
    private final AuditService auditService;

    // ─────────────────────────────────────────────────────────
    // REQUIRED (default) — join existing tx or create new one
    // ─────────────────────────────────────────────────────────

    /**
     * REQUIRED — the standard flow.
     *
     * Flow:
     *  1. [REQUIRED]      createOrder()      → starts tx
     *  2. [REQUIRES_NEW]  auditService.log() → own tx, commits even if order fails
     *  3. [MANDATORY]     paymentService.deductBalance() → joins this tx (mandatory!)
     *  4. Commits all together if no exception
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Order createOrder(CreateOrderRequest request) {
        log.info("[REQUIRED] createOrder — starting main transaction");

        Customer customer = customerRepository.findById(request.getCustomerId())
                .orElseThrow(() -> new RuntimeException("Customer not found: " + request.getCustomerId()));

        // Build order
        Order order = Order.builder()
                .orderNumber(UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .status(Order.OrderStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .customer(customer)
                .totalAmount(0.0)
                .build();

        // Build order items (One Order → Many OrderItems)
        double total = 0.0;
        for (CreateOrderRequest.ItemRequest itemReq : request.getItems()) {
            double subtotal = itemReq.getQuantity() * itemReq.getUnitPrice();
            OrderItem item = OrderItem.builder()
                    .productName(itemReq.getProductName())
                    .quantity(itemReq.getQuantity())
                    .unitPrice(itemReq.getUnitPrice())
                    .subtotal(subtotal)
                    .order(order)
                    .build();
            order.getItems().add(item);
            total += subtotal;
        }
        order.setTotalAmount(total);

        // Save order (cascades to items)
        Order saved = orderRepository.save(order);

        // [REQUIRES_NEW] — audit log is saved in its own tx immediately
        // Even if something below fails and this tx rolls back, the audit log stays
        auditService.log("ORDER_CREATED", "Order", saved.getId(),
                "Order #" + saved.getOrderNumber() + " created for customer " + customer.getName());

        // [MANDATORY] — deduct balance MUST run inside THIS transaction
        paymentService.deductBalance(customer.getId(), total);

        saved.setStatus(Order.OrderStatus.CONFIRMED);
        orderRepository.save(saved);

        log.info("[REQUIRED] createOrder — transaction will commit now");
        return saved;
    }

    /**
     * Demonstrates REQUIRES_NEW audit survives a failed order.
     *
     * If simulateFail=true, the order creation fails after audit logging.
     * The main tx rolls back (order not saved), but the audit log IS saved
     * because it used REQUIRES_NEW.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Order createOrderWithFailure(CreateOrderRequest request, boolean simulateFail) {
        log.info("[REQUIRED] createOrderWithFailure — tx started");

        Customer customer = customerRepository.findById(request.getCustomerId())
                .orElseThrow(() -> new RuntimeException("Customer not found"));

        // [REQUIRES_NEW] — this audit commits immediately in its own tx
        auditService.log("ORDER_ATTEMPTED", "Order", null,
                "Order attempt for customer " + customer.getName());

        if (simulateFail) {
            log.warn("[REQUIRED] Simulating failure — main tx will roll back, but audit log stays!");
            throw new RuntimeException("Simulated failure — order rolled back, audit log survived ✅");
        }

        return createOrder(request);
    }

    /**
     * Demonstrates NESTED propagation with partial rollback.
     *
     * Flow:
     *  1. [REQUIRED]  createOrderWithDiscount() → main tx
     *  2. [REQUIRED]  createOrder()             → joins main tx
     *  3. [NESTED]    applyDiscount()           → savepoint inside main tx
     *     → if discount fails, only savepoint rolls back, order still saves ✅
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Order createOrderWithDiscount(CreateOrderRequest request, Double discountAmount) {
        log.info("[REQUIRED] createOrderWithDiscount — tx started");

        Order order = createOrder(request);

        try {
            // [NESTED] — if this fails, rolls back to savepoint only
            paymentService.applyDiscount(request.getCustomerId(), discountAmount);
            log.info("[NESTED] Discount applied successfully");
        } catch (Exception e) {
            // Catch the nested rollback — outer transaction continues!
            log.warn("[NESTED] Discount failed and rolled back to savepoint, but order is still saved: {}", e.getMessage());
        }

        return order;
    }

    // ─────────────────────────────────────────────────────────
    // Read operations
    // ─────────────────────────────────────────────────────────

    /**
     * SUPPORTS — reads orders. Joins tx if called from transactional context,
     * otherwise runs without one (perfectly fine for reads).
     */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<Order> getOrdersByCustomer(Long customerId) {
        log.info("[SUPPORTS] getOrdersByCustomer — joins tx if exists, no tx if standalone");
        return orderRepository.findByCustomerIdWithItems(customerId);
    }

    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public Order getOrderById(Long orderId) {
        log.info("[SUPPORTS] getOrderById — joins tx if exists, no tx if standalone");
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new RuntimeException("Order not found: " + orderId));
    }

    /**
     * REQUIRED — cancelling an order must always be in a transaction.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Order cancelOrder(Long orderId) {
        log.info("[REQUIRED] cancelOrder — tx started or joined");

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new RuntimeException("Order not found: " + orderId));

        if (order.getStatus() == Order.OrderStatus.DELIVERED) {
            throw new RuntimeException("Cannot cancel a delivered order");
        }

        order.setStatus(Order.OrderStatus.CANCELLED);
        Order saved = orderRepository.save(order);

        // [REQUIRES_NEW] — audit log persists even if this tx eventually fails
        auditService.log("ORDER_CANCELLED", "Order", orderId,
                "Order #" + order.getOrderNumber() + " cancelled");

        return saved;
    }
}
