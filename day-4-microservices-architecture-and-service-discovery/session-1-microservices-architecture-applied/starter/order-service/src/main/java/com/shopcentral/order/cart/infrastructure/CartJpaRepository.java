package com.shopcentral.order.cart.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CartJpaRepository extends JpaRepository<CartEntity, String> {
}
