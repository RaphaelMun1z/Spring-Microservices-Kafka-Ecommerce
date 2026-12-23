package io.github.ecommerce.product_service.services;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.entities.CatalogCategory;
import io.github.ecommerce.product_service.entities.CatalogFamily;
import io.github.ecommerce.product_service.entities.SkuDetails;
import io.github.ecommerce.product_service.repositories.CatalogCategoryRepository;
import io.github.ecommerce.product_service.repositories.CatalogFamilyRepository;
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
    private final CatalogFamilyRepository families;

    public CatalogService(CatalogPriceRepository products, JdbcTemplate jdbc, CatalogCategoryRepository categories,
        CatalogFamilyRepository families) {
        this.products = products;
        this.jdbc = jdbc;
        this.categories = categories;
        this.families = families;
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
            List<String> categoryIds = descendants(categoryId);
            return categoryIds.isEmpty() ? Page.empty(pageable)
                : products.findInCategories(categoryIds, search, includeInactive, pageable);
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
        lockHierarchy();
        CatalogCategory category = categories.findById(id).orElseGet(() -> new CatalogCategory(id, name));
        category.rename(name);
        return categories.saveAndFlush(category);
    }

    @Transactional
    public CatalogPrice assignCategory(String productId, String categoryId) {
        return assignCategories(productId, categoryId == null ? List.of() : List.of(categoryId));
    }

    @Transactional
    public CatalogCategory assignParent(String id, String parentId) {
        lockHierarchy();
        var category = categories.findById(id).orElseThrow(() -> new NotFoundException("Categoria não encontrada."));
        if (parentId != null) {
            if (parentId.isBlank() || parentId.length() > 100) throw new BusinessException("Categoria pai inválida.");
            if (!categories.existsById(parentId)) throw new NotFoundException("Categoria pai não encontrada.");
            if (descendants(id).contains(parentId)) throw new BusinessException("A hierarquia de categorias não pode conter ciclos.");
        }
        category.assignParent(parentId);
        return categories.saveAndFlush(category);
    }

    private void lockHierarchy() {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "category:hierarchy");
    }

    private List<String> descendants(String categoryId) {
        return jdbc.queryForList("""
            with recursive descendants(id) as (
                select id from catalog_categories where id = ?
                union
                select c.id from catalog_categories c join descendants d on c.parent_id = d.id
            )
            select id from descendants
            """, String.class, categoryId);
    }

    @Transactional
    public CatalogPrice assignCategories(String productId, List<String> categoryIds) {
        if (categoryIds == null || categoryIds.size() > 50 ||
            categoryIds.stream().anyMatch(id -> id == null || id.isBlank() || id.length() > 100) ||
            categoryIds.stream().distinct().count() != categoryIds.size()) {
            throw new BusinessException("Categorias inválidas ou duplicadas.");
        }
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "catalog:" + productId);
        CatalogPrice product = products.findById(productId).orElseThrow(() -> new NotFoundException("Produto nao encontrado."));
        if (categories.findAllById(categoryIds).size() != categoryIds.size()) {
            throw new NotFoundException("Categoria nao encontrada.");
        }
        product.assignCategories(categoryIds);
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
        return save(id, name, description, price, active, null);
    }

    @Transactional
    public CatalogPrice save(String id, String name, String description, BigDecimal price, boolean active, SkuDetails details) {
        if (id == null || id.isBlank() || id.length() > 100) {
            throw new BusinessException("Identificador do produto inválido.");
        }
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "catalog:" + id);
        if (families.existsById(id)) throw new BusinessException("Identificador pertence a uma família não vendável.");
        CatalogPrice product = products.findById(id).orElseGet(() -> new CatalogPrice(id, price));
        product.update(name, description, price, active);
        if (details != null) {
            if (details.familyId() != null && !families.existsById(details.familyId())) {
                throw new NotFoundException("Família do SKU não encontrada.");
            }
            product.updateSku(details);
        }
        return products.saveAndFlush(product);
    }

    @Transactional
    public CatalogFamily saveFamily(String id, String name, String description) {
        if (id == null || id.isBlank() || id.length() > 100 || id.equals("admin")) {
            throw new BusinessException("Identificador da família inválido.");
        }
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "catalog:" + id);
        if (products.existsById(id)) throw new BusinessException("Identificador já pertence a um SKU vendável.");
        var family = families.findById(id).orElseGet(() -> new CatalogFamily(id, name, description));
        family.update(name, description);
        return families.saveAndFlush(family);
    }

    @Transactional(readOnly = true)
    public Page<CatalogFamily> families(int page, int size, boolean includeEmpty) {
        if (page < 0 || size < 1 || size > 100) throw new BusinessException("Paginação inválida.");
        var pageable = PageRequest.of(page, size, Sort.by("id"));
        return includeEmpty ? families.findAll(pageable) : families.findAvailable(pageable);
    }

    @Transactional(readOnly = true)
    public CatalogFamily findFamily(String id, boolean includeEmpty) {
        var family = families.findById(id).orElseThrow(() -> new NotFoundException("Família não encontrada."));
        if (!includeEmpty && !products.existsByFamilyIdAndActiveTrue(id)) {
            throw new NotFoundException("Família sem SKUs disponíveis.");
        }
        return family;
    }

    @Transactional(readOnly = true)
    public Page<CatalogPrice> variants(String familyId, int page, int size, boolean includeInactive) {
        findFamily(familyId, includeInactive);
        if (page < 0 || size < 1 || size > 100) throw new BusinessException("Paginação inválida.");
        var pageable = PageRequest.of(page, size, Sort.by("productId"));
        return includeInactive ? products.findByFamilyId(familyId, pageable)
            : products.findByFamilyIdAndActiveTrue(familyId, pageable);
    }
}
