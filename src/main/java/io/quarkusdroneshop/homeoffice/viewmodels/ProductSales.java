package io.quarkusdroneshop.homeoffice.viewmodels;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import io.quarkusdroneshop.homeoffice.domain.Item;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "productsales")
public class ProductSales extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "id_seq_gen")
    @SequenceGenerator(name = "id_seq_gen", allocationSize = 1)
    public Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true)
    public Item item;

    @Column(nullable = false, updatable = false)
    public Instant createdTimestamp;

    @PrePersist
    public void onCreate() {
        this.createdTimestamp = Instant.now();
    }

    @OneToMany(mappedBy = "productSales", cascade = CascadeType.ALL, orphanRemoval = true)
    public List<ProductItemSales> productItemSales = new ArrayList<>();

    public static ProductSales findByItem(Item item) {
        return find("item", item).firstResult();
    }

    public ProductSales() {}

    public ProductSales(Item item) {
        this.item = item;
    }

    public void addProductItemSale(ProductItemSales itemSales) {
        productItemSales.add(itemSales);
        itemSales.setProductSales(this);
    }

    public Item getItem() {
        return this.item;
    }
}

