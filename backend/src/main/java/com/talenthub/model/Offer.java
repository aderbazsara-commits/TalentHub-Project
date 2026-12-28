package com.talenthub.model;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "offers")
public class Offer {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Integer id;
    @Column(name = "company_id") private Integer companyId;
    private String title;
    private String description;
    private String location;
    private String contract;
    private String status;
    @Column(name = "closes_on") private LocalDate closesOn;

    public Integer getId() { return id; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getLocation() { return location; }
    public String getContract() { return contract; }
    public LocalDate getClosesOn() { return closesOn; }
}
