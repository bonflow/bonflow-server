package ch.bonflow.ordering;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** What was paid with one submission: amount, method (name copied) and for cash the handed over amount. */
@Entity
@Table(name = "order_payment")
class OrderPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "submission_no", nullable = false)
    private int submissionNo;

    @Column(name = "payment_method_id", nullable = false)
    private Long paymentMethodId;

    @Column(name = "method_name", nullable = false, length = 100)
    private String methodName;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(precision = 10, scale = 2)
    private BigDecimal tendered;

    @Column(name = "change_given", precision = 10, scale = 2)
    private BigDecimal changeGiven;

    @Column(name = "paid_at", nullable = false)
    private Instant paidAt;

    protected OrderPayment() {
    }

    OrderPayment(UUID orderId, int submissionNo, Long paymentMethodId, String methodName, BigDecimal amount,
            BigDecimal tendered, BigDecimal changeGiven, Instant paidAt) {
        this.orderId = orderId;
        this.submissionNo = submissionNo;
        this.paymentMethodId = paymentMethodId;
        this.methodName = methodName;
        this.amount = amount;
        this.tendered = tendered;
        this.changeGiven = changeGiven;
        this.paidAt = paidAt;
    }

    int getSubmissionNo() {
        return submissionNo;
    }

    UUID getOrderId() {
        return orderId;
    }

    String getMethodName() {
        return methodName;
    }

    BigDecimal getAmount() {
        return amount;
    }

    BigDecimal getTendered() {
        return tendered;
    }

    BigDecimal getChangeGiven() {
        return changeGiven;
    }

    Instant getPaidAt() {
        return paidAt;
    }

    OrderView.PaymentView toView() {
        return new OrderView.PaymentView(paymentMethodId, methodName, submissionNo, amount, tendered, changeGiven,
                paidAt);
    }
}
