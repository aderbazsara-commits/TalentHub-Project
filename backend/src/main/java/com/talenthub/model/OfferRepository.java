package com.talenthub.model;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OfferRepository extends JpaRepository<Offer, Integer> {
    List<Offer> findByStatusOrderByIdDesc(String status);
}
