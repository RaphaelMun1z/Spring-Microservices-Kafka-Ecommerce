package io.github.ecommerce.product_service.entities;

import jakarta.persistence.*;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;

@Entity
@Table(name = "catalog_categories")
public class CatalogCategory {
    @Id
    @Column(length = 100)
    private String id;
    @Column(nullable = false, length = 160)
    private String name;
    @Column(length = 100)
    private String parentId;

    protected CatalogCategory() {}
    public CatalogCategory(String id, String name) {
        if (id == null || id.isBlank() || id.length() > 100) {
            throw new BusinessException("Identificador da categoria inválido.");
        }
        this.id = id;
        rename(name);
    }

    public void rename(String name) {
        if (name == null || name.isBlank() || name.length() > 160) {
            throw new BusinessException("Nome da categoria inválido.");
        }
        this.name = name.strip();
    }
    public String getId() { return id; }
    public String getName() { return name; }
    public String getParentId() { return parentId; }

    public void assignParent(String parentId) {
        if (id.equals(parentId)) throw new BusinessException("Uma categoria não pode ser sua própria categoria pai.");
        this.parentId = parentId;
    }
}
