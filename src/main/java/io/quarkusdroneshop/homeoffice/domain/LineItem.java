package io.quarkusdroneshop.homeoffice.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Id;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;

@Entity
@Table(name = "lineItems")
public class LineItem extends PanacheEntityBase {

    // @GeneratedValue(strategy = GenerationType.UUID) は、id に事前に値を設定していても
    // persist 時に無条件で新しいランダムUUIDを生成し上書きしてしまうため使用しない
    // (Kafka の itemId をそのまま主キーとして引き継ぐ設計と両立できなかった)。
    // id は必ずアプリ側(OrderService#newLineItem)で明示的に設定する。
    @Id
    public UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "order_id")
    public Order order;

    @Enumerated(EnumType.STRING)
    @Column(name = "item", nullable = false)
    private Item item;

    @Column(name = "price")
    private BigDecimal price;

    @Column(name = "preparedBy")
    private String preparedBy;

    @Column(name = "preparedDate")
    private String preparedDate;


    public LineItem() {
    }

    public LineItem(Item item, BigDecimal price, String preparedBy) {
        this.item = item;
        this.price = price;
        this.preparedBy = preparedBy;
    }

    public LineItem(Item item, BigDecimal price, String preparedBy, Order order ) {
        this.item = item;
        this.price = price;
        this.preparedBy = preparedBy;
        this.order = order;
    }

    @Override
    public String toString() {
        return new StringJoiner(", ", LineItem.class.getSimpleName() + "[", "]")
                .add("item=" + item)
                .add("price=" + price)
                .add("preparedBy='" + preparedBy + "'")
                .add("id=" + id)
                .toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        LineItem lineItem = (LineItem) o;

        if (item != lineItem.item) {
            return false;
        }
        if (price != null ? !price.equals(lineItem.price) : lineItem.price != null) {
            return false;
        }
        if (preparedBy != null ? !preparedBy.equals(lineItem.preparedBy) : lineItem.preparedBy != null) {
            return false;
        }
        // Order.equals は lineItems を比べ、lineItems の要素は LineItem.equals を呼ぶため、
        // order 全体を比べると相互再帰 (StackOverflowError) になる。注文は、注文 ID だけで比べる
        return Objects.equals(orderIdOf(order), orderIdOf(lineItem.order));
    }

    @Override
    public int hashCode() {
        int result = item != null ? item.hashCode() : 0;
        result = 31 * result + (price != null ? price.hashCode() : 0);
        result = 31 * result + (preparedBy != null ? preparedBy.hashCode() : 0);
        // order.hashCode() は lineItems.hashCode() を呼ぶので、使わない (相互再帰になる)
        result = 31 * result + Objects.hashCode(orderIdOf(order));
        return result;
    }

    private static String orderIdOf(Order o) {
        return o != null ? o.orderId : null;
    }

    public Item getItem() {
        return item;
    }

    public void setItem(Item item) {
        this.item = item;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public String getPreparedBy() {
        return preparedBy;
    }

    public void setPreparedBy(String preparedBy) {
        this.preparedBy = preparedBy;
    }

    public Order getOrder() {
        return order;
    }

    public void setOrder(Order order) {
        this.order = order;
    }
    
}
