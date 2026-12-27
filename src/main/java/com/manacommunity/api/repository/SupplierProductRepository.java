package com.manacommunity.api.repository;

import com.manacommunity.api.model.ProcurementCategory;
import com.manacommunity.api.model.SupplierProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SupplierProductRepository extends JpaRepository<SupplierProduct, Long> {

    List<SupplierProduct> findBySupplierIdAndActiveTrue(Long supplierId);

    List<SupplierProduct> findBySupplierIdAndCategoryAndActiveTrue(Long supplierId, ProcurementCategory category);

    List<SupplierProduct> findByCategoryAndActiveTrue(ProcurementCategory category);

    @Query("SELECT p FROM SupplierProduct p JOIN FETCH p.supplier WHERE p.active = true ORDER BY p.id DESC")
    List<SupplierProduct> findAllActiveWithSupplier();

    @Query("SELECT p FROM SupplierProduct p JOIN FETCH p.supplier WHERE p.active = true AND p.category = :category ORDER BY p.id DESC")
    List<SupplierProduct> findByCategoryActiveWithSupplier(@Param("category") ProcurementCategory category);

    @Query("SELECT p FROM SupplierProduct p JOIN FETCH p.supplier WHERE p.active = true " +
           "AND LOWER(p.name) LIKE :pattern ORDER BY p.id DESC")
    List<SupplierProduct> searchActiveByPattern(@Param("pattern") String pattern);

    @Query("SELECT p FROM SupplierProduct p JOIN FETCH p.supplier WHERE p.active = true " +
           "AND p.category = :category AND LOWER(p.name) LIKE :pattern ORDER BY p.id DESC")
    List<SupplierProduct> searchByCategoryAndPattern(@Param("category") ProcurementCategory category, @Param("pattern") String pattern);

    default List<SupplierProduct> search(ProcurementCategory category, String search) {
        boolean hasSearch = search != null && !search.isBlank();
        if (!hasSearch) {
            return category == null ? findAllActiveWithSupplier() : findByCategoryActiveWithSupplier(category);
        }
        String pattern = "%" + search.trim().toLowerCase() + "%";
        return category == null ? searchActiveByPattern(pattern) : searchByCategoryAndPattern(category, pattern);
    }
}
