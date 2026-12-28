package com.talenthub.model;

import jakarta.persistence.*;

@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Integer id;
    @Column(name = "company_id") private Integer companyId;
    private String email;
    @Column(name = "password_hash") private String passwordHash;
    private String role;

    public Integer getId() { return id; }
    public Integer getCompanyId() { return companyId; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getRole() { return role; }
}
