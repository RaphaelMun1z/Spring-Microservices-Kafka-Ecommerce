package io.github.ecommerce.product_service.services;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.entities.CatalogCategory;
import io.github.ecommerce.product_service.repositories.CatalogCategoryRepository;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import io.github.ecommerce.product_service.exceptions.models.NotFoundException;
import io.github.ecommerce.product_service.repositories.CatalogPriceRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class CatalogService {
    private final CatalogPriceRepository products;
    private final JdbcTemplate jdbc;
    private final CatalogCategoryRepository categories;

    public CatalogService(CatalogPriceRepository products, JdbcTemplate jdbc, CatalogCategoryRepository categories) {
        this.products = products;
        this.jdbc = jdbc;
        this.categories = categories;
    }

    @Transactional(readOnly = true)
    public Page<CatalogPrice> list(String search, int page, int size, boolean includeInactive) {
        return list(search, page, size, includeInactive, null);
    }

    @Transactional(readOnly = true)
    public Page<CatalogPrice> list(String search, int page, int size, boolean includeInactive, String categoryId) {
        if (page < 0 || size < 1 || size > 100 || search == null || search.length() > 160 ||
            (categoryId != null && (categoryId.isBlank() || categoryId.length() > 100))) {
            throw new BusinessException("Parâmetros de pesquisa inválidos.");
        }
        var pageable = PageRequest.of(page, size, Sort.by("productId"));
        if (categoryId != null) {
            return includeInactive ? products.findByCategoryIdAndNameContainingIgnoreCase(categoryId, search, pageable)
                : products.findByCategoryIdAndActiveTrueAndNameContainingIgnoreCase(categoryId, search, pageable);
        }
        return includeInactive ? products.findByNameContainingIgnoreCase(search, pageable)
            : products.findByActiveTrueAndNameContainingIgnoreCase(search, pageable);
    }

    @Transactional(readOnly = true)
    public CatalogPrice findActive(String id) {
        return products.findById(id).filter(CatalogPrice::isActive)
            .orElseThrow(() -> new NotFoundException("Produto não encontrado."));
    }

    @Transactional(readOnly = true)
    public List<CatalogPrice> quote(List<String> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 100 ||
            ids.stream().anyMatch(id -> id == null || id.isBlank() || id.length() > 100)) {
            throw new BusinessException("Produtos inválidos para cotação.");
        }
        Set<String> requested = Set.copyOf(ids);
        List<CatalogPrice> result = products.findAllById(requested).stream().filter(CatalogPrice::isActive).toList();
        if (!result.stream().map(CatalogPrice::getProductId).collect(Collectors.toSet()).equals(requested)) {
            throw new NotFoundException("Produto não encontrado ou inativo.");
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Page<CatalogCategory> categories(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new BusinessException("Paginacao invalida.");
        return categories.findAll(PageRequest.of(page, size, Sort.by("id")));
    }

    @Transactional
    public CatalogCategory saveCategory(String id, String name) {
        if (id == null || id.isBlank() || id.length() > 100 || name == null || name.isBlank() || name.length() > 160) {
            throw new BusinessException("Categoria invalida.");
        }
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "category:" + id);
        CatalogCategory category = categories.findById(id).orElseGet(() -> new CatalogCategory(id, name));
        category.rename(name);
        return categories.saveAndFlush(category);
    }

    @Transactional
    public CatalogPrice assignCategory(String productId, String categoryId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "catalog:" + productId);
        CatalogPrice product = products.findById(productId).orElseThrow(() -> new NotFoundException("Produto nao encontrado."));
        if (categoryId != null && !categories.existsById(categoryId)) {
            throw new NotFoundException("Categoria nao encontrada.");
        }
        product.assignCategory(categoryId);
        return products.saveAndFlush(product);
    }

    @Transactional
    public CatalogPrice deactivate(String id) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "catalog:" + id);
        CatalogPrice product = products.findById(id).orElseThrow(() -> new NotFoundException("Produto não encontrado."));
        product.deactivate();
        return products.saveAndFlush(product);
    }

    @Transactional
    public CatalogPrice save(String id, String name, String description, BigDecimal price, boolean active) {
        if (id == null || id.isBlank() || id.length() > 100) {
            throw new BusinessException("Identificador do produto inválido.");
        }
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "catalog:" + id);
        CatalogPrice product = products.findById(id).orElseGet(() -> new CatalogPrice(id, price));
        product.update(name, description, price, active);
        return products.saveAndFlush(product);
    }
}
