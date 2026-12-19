package io.quarkusdroneshop.homeoffice.infrastructure.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import io.quarkusdroneshop.homeoffice.domain.Item;

import jakarta.validation.constraints.NotNull;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "itemsales")
public class ItemSales extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "id_seq_gen")
    @SequenceGenerator(name = "id_seq_gen", allocationSize = 1)
    public Long id;

    @ManyToOne
    @JoinColumn(name = "store_server_sales_id")
    private StoreServerSales storeServerSales;

    @NotNull
    @Enumerated(EnumType.STRING)
    public Item item;

    @NotNull
    public long salesTotal;

    @NotNull
    public double price;

    @NotNull
    public double revenue;

    public Instant date;

    public ItemSales() {}

    public ItemSales(Item item, long salesTotal, double revenue) {
        this.item = item;
        this.salesTotal = salesTotal;
        this.revenue = revenue;
    }

    public ItemSales(Item item, long salesTotal, double revenue, Instant date, double price) {
        this.item = item;
        this.salesTotal = salesTotal;
        this.revenue = revenue;
        this.date = Instant.now();
        this.price = price;
    }

    public void setItem(Item item) {
        this.item = item;
    }

    public void setPrice(double price) {
        this.price = price;
    }

    public void setSalesTotal(long salesTotal) {
        this.salesTotal = salesTotal;
    }

    public void setRevenue(double revenue) {
        this.revenue = revenue;
    }

    public StoreServerSales getStoreServerSales() {
        return this.storeServerSales;
    }

    public void setStoreServerSales(StoreServerSales storeServerSales) {
        this.storeServerSales = storeServerSales;
    }

}
