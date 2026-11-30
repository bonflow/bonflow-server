package ch.bonflow.ordering;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface OrderPaymentRepository extends JpaRepository<OrderPayment, Long> {

    List<OrderPayment> findAllByOrderIdOrderById(UUID orderId);

    List<OrderPayment> findAllByPaidAtGreaterThanEqualAndPaidAtLessThanOrderByPaidAt(Instant from, Instant to);
}
