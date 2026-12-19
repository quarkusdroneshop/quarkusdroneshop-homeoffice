package io.quarkusdroneshop.homeoffice.viewmodels;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import io.quarkusdroneshop.homeoffice.domain.Item;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "productitemsales")
public class ProductItemSales extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "id_seq_gen")
    @SequenceGenerator(name = "id_seq_gen", allocationSize = 1)
    public Long id;

    public String name;
    public BigDecimal salesTotal;
    public BigDecimal revenue;
    public Instant saleDate;
    public String preparedBy;

    @ManyToOne
    @JoinColumn(name = "product_sales_id")
    public ProductSales productSales;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    public Item item;

    public ProductItemSales() {}

    public void setProductSales(ProductSales productSales) {
        this.productSales = productSales;
    }

    public ProductItemSales(Item item, BigDecimal salesTotal, BigDecimal revenue, Instant saleDate) {
        this.item = item;
        this.salesTotal = salesTotal;
        this.revenue = revenue;
        this.saleDate = saleDate;
    }

    public void setSalesTotal(BigDecimal salesTotal) {
        this.salesTotal = salesTotal;
    }
    public void setPreparedBy(String preparedBy) {
        this.preparedBy = preparedBy;
    }
}
