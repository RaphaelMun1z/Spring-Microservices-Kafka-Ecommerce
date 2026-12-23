package io.github.ecommerce.product_service.entities;

import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import jakarta.persistence.*;

@Entity
@Table(name = "catalog_families")
public class CatalogFamily {
    @Id
    @Column(length = 100)
    private String id;
    @Column(nullable = false, length = 160)
    private String name;
    @Column(length = 2000)
    private String description;

    protected CatalogFamily() {}

    public CatalogFamily(String id, String name, String description) {
        if (id == null || id.isBlank() || id.length() > 100) {
            throw new BusinessException("Identificador da família inválido.");
        }
        this.id = id;
        update(name, description);
    }

    public void update(String name, String description) {
        if (name == null || name.isBlank() || name.length() > 160 ||
            (description != null && description.length() > 2000)) {
            throw new BusinessException("Dados da família inválidos.");
        }
        this.name = name.strip();
        this.description = description;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
}
