package br.com.starprotecaoai.starprotecaoapi.shared.security;

import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

public final class DataScopeSpecs {

    private DataScopeSpecs() {}

    public static <T> Specification<T> inUnit(UUID unitId) {
        return (root, query, cb) -> cb.equal(root.get("unit").get("id"), unitId);
    }

    public static <T> Specification<T> ownedBySeller(UUID sellerId) {
        return (root, query, cb) -> cb.equal(root.get("seller").get("id"), sellerId);
    }

    public static <T> Specification<T> ownedBySellerViaContract(UUID sellerId) {
        return (root, query, cb) -> cb.equal(root.get("contract").get("seller").get("id"), sellerId);
    }

    public static <T> Specification<T> hasId(UUID id) {
        return (root, query, cb) -> cb.equal(root.get("id"), id);
    }

    public static <T> Specification<T> withStatus(Enum<?> status) {
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static <T> Specification<T> withCustomerId(UUID customerId) {
        return (root, query, cb) -> cb.equal(root.get("customer").get("id"), customerId);
    }

    public static <T> Specification<T> withContractId(UUID contractId) {
        return (root, query, cb) -> cb.equal(root.get("contract").get("id"), contractId);
    }

    public static <T> Specification<T> withType(Enum<?> type) {
        return (root, query, cb) -> cb.equal(root.get("type"), type);
    }
}
