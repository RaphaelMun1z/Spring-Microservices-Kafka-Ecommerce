package io.github.ecommerce.product_service.entities;

import jakarta.persistence.*;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.math.RoundingMode;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

@Entity
@Table(name = "catalog_prices")
public class CatalogPrice {
    @Id
    @Column(length = 100)
    private String productId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false)
    private boolean active;

    @Column(length = 100)
    private String categoryId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "catalog_product_additional_categories", joinColumns = @JoinColumn(name = "product_id"))
    @Column(name = "category_id", nullable = false, length = 100)
    private Set<String> additionalCategoryIds = new HashSet<>();

    @Column(length = 100)
    private String familyId;
    @Column(length = 160)
    private String brand;
    private Integer weightGrams;
    private Integer lengthMm;
    private Integer widthMm;
    private Integer heightMm;
    @Column(length = 8)
    private String ncm;
    @Column(length = 14)
    private String gtin;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "catalog_sku_attributes", joinColumns = @JoinColumn(name = "product_id"))
    @MapKeyColumn(name = "attribute_name", length = 80)
    @Column(name = "attribute_value", nullable = false, length = 160)
    private Map<String, String> attributes = new HashMap<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "catalog_sku_images", joinColumns = @JoinColumn(name = "product_id"))
    @OrderColumn(name = "image_position")
    @Column(name = "image_url", nullable = false, length = 2048)
    private List<String> imageUrls = new ArrayList<>();

    protected CatalogPrice() {}

    public String getCategoryId() { return categoryId; }
    public List<String> getCategoryIds() {
        return Stream.concat(Stream.ofNullable(categoryId), additionalCategoryIds.stream().sorted()).distinct().toList();
    }

    public void assignCategories(List<String> categoryIds) {
        categoryId = categoryIds.isEmpty() ? null : categoryIds.getFirst();
        additionalCategoryIds.clear();
        additionalCategoryIds.addAll(categoryIds);
        additionalCategoryIds.remove(categoryId);
    }

    public SkuDetails getSku() {
        return new SkuDetails(familyId, brand, weightGrams, lengthMm, widthMm, heightMm, ncm, gtin, attributes, imageUrls);
    }

    public void updateSku(SkuDetails details) {
        familyId = details.familyId();
        brand = details.brand();
        weightGrams = details.weightGrams();
        lengthMm = details.lengthMm();
        widthMm = details.widthMm();
        heightMm = details.heightMm();
        ncm = details.ncm();
        gtin = details.gtin();
        attributes.clear();
        attributes.putAll(details.attributes());
        imageUrls.clear();
        imageUrls.addAll(details.imageUrls());
    }

    public CatalogPrice(String productId, BigDecimal unitPrice) {
        if (productId == null || productId.isBlank() || productId.length() > 100) {
            throw new BusinessException("Identificador do produto inválido.");
        }
        this.productId = productId;
        update(productId, null, unitPrice, true);
    }

    public void update(String name, String description, BigDecimal price, boolean active) {
        if (name == null || name.isBlank() || name.length() > 160 ||
            (description != null && description.length() > 2000)) {
            throw new BusinessException("Dados de produto inválidos.");
        }
        this.unitPrice = validatePrice(price);
        this.name = name.strip();
        this.description = description;
        this.active = active;
    }

    static BigDecimal validatePrice(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 ||
            amount.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new BusinessException("Preço inválido.");
        }
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new BusinessException("Preço deve ter até duas casas decimais.");
        }
    }

    public BigDecimal getUnitPrice() { return unitPrice; }
    public String getProductId() { return productId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public void deactivate() { active = false; }
    public boolean isActive() { return active; }
}
