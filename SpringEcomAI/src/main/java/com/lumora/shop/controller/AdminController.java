package com.lumora.shop.controller;

import com.lumora.shop.model.AppUser;
import com.lumora.shop.model.Order;
import com.lumora.shop.model.OrderItem;
import com.lumora.shop.model.OrderStatus;
import com.lumora.shop.model.Role;
import com.lumora.shop.model.dto.CustomerSummary;
import com.lumora.shop.repo.OrderRepo;
import com.lumora.shop.repo.UserRepo;
import com.lumora.shop.vector.ReindexResult;
import com.lumora.shop.vector.VectorIndexService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Admin management and maintenance endpoints. ADMIN only (see SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final VectorIndexService vectorIndexService;
    private final UserRepo userRepo;
    private final OrderRepo orderRepo;

    public AdminController(VectorIndexService vectorIndexService, UserRepo userRepo, OrderRepo orderRepo) {
        this.vectorIndexService = vectorIndexService;
        this.userRepo = userRepo;
        this.orderRepo = orderRepo;
    }

    /** Lists all customer accounts with order counts and spend (no password hashes). */
    @GetMapping("/customers")
    public ResponseEntity<List<CustomerSummary>> listCustomers() {
        List<AppUser> customers = userRepo.findByRoleOrderByCreatedAtDesc(Role.USER);
        Map<Long, List<Order>> ordersByUser = orderRepo.findAll().stream()
                .filter(o -> o.getUser() != null)
                .collect(Collectors.groupingBy(o -> o.getUser().getId()));

        List<CustomerSummary> result = customers.stream().map(u -> {
            List<Order> userOrders = ordersByUser.getOrDefault(u.getId(), List.of());
            BigDecimal totalSpent = userOrders.stream()
                    .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                    .flatMap(o -> o.getItems().stream())
                    .map(OrderItem::getTotalPrice)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            return new CustomerSummary(
                    u.getId(),
                    u.getFullName(),
                    u.getEmail(),
                    u.getPhone(),
                    u.getAddressLine1(),
                    u.getAddressLine2(),
                    u.getCity(),
                    u.getState(),
                    u.getPincode(),
                    u.getCreatedAt(),
                    userOrders.size(),
                    totalSpent
            );
        }).toList();

        return ResponseEntity.ok(result);
    }

    /** Rebuilds the vector index from the database. Run once after upgrading from the old index schema. */
    @PostMapping("/reindex")
    public ResponseEntity<ReindexResult> reindex() {
        return ResponseEntity.ok(vectorIndexService.reindexAll());
    }
}
