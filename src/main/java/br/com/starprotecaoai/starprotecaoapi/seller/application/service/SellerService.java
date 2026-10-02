package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserTenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.event.SellerStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.*;

@Service
@RequiredArgsConstructor
public class SellerService {

    private final SellerRepository sellerRepository;
    private final SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    private final UserRepository userRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final UserUnitAssignmentRepository userUnitAssignmentRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public SellerResponse create(UUID tenantId, CreateSellerRequest request) {
        Seller seller = doCreate(tenantId, request);
        return toResponse(seller);
    }

    @Transactional
    public SellerResponse create(UUID tenantId, UUID unitId, CreateSellerRequest request) {
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada: " + unitId));

        Seller seller = doCreate(tenantId, request);

        int nextPosition = seller.getStatus() == SellerStatus.ACTIVE
                ? sellerUnitAssignmentRepository.findMaxRoundRobinPositionByUnitId(unitId) + 1
                : 0;

        SellerUnitAssignment assignment = SellerUnitAssignment.builder()
                .seller(seller)
                .unit(unit)
                .roundRobinPosition(seller.getStatus() == SellerStatus.ACTIVE ? nextPosition : null)
                .build();
        sellerUnitAssignmentRepository.save(assignment);

        // Also create UserUnitAssignment so the seller can access this unit after login
        if (!userUnitAssignmentRepository.existsByUserIdAndUnitId(seller.getUser().getId(), unitId)) {
            UserUnitAssignment userAssignment = UserUnitAssignment.builder()
                    .user(seller.getUser())
                    .unit(unit)
                    .tenantId(tenantId)
                    .build();
            userUnitAssignmentRepository.save(userAssignment);
        }

        return toResponse(seller);
    }

    private Seller doCreate(UUID tenantId, CreateSellerRequest request) {
        Tenant tenant = findTenantOrThrow(tenantId);
        String email = normalizeEmail(request.email());

        // Nunca reaproveitar um User já existente (possivelmente de OUTRO tenant): isso vazava o
        // fullName/phone reais dele na resposta 201, concedia role SELLER sem consentimento e ignorava
        // a senha enviada. Se o e-mail já pertence a alguém, rejeita — sem ecoar dados pessoais.
        var existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            boolean alreadySellerHere = sellerRepository
                    .findByUserIdAndTenantId(existing.get().getId(), tenantId).isPresent();
            throw new IllegalArgumentException(alreadySellerHere
                    ? "Já existe um vendedor com este email neste tenant"
                    : "Não foi possível criar o vendedor com os dados informados");
        }

        User user = User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.name().trim())
                .phone(request.phone() != null ? digitsOnly(request.phone()) : null)
                .build();
        user = userRepository.save(user);

        if (!userTenantRoleRepository.existsByUserIdAndTenantId(user.getId(), tenantId)) {
            UserTenantRole role = UserTenantRole.builder()
                    .user(user)
                    .tenant(tenant)
                    .role(TenantRole.SELLER)
                    .build();
            userTenantRoleRepository.save(role);
        }

        Seller seller = Seller.builder()
                .user(user)
                .tenant(tenant)
                .cargo(blankToNull(request.cargo()))
                .build();
        return sellerRepository.saveAndFlush(seller);
    }

    @Transactional(readOnly = true)
    public SellerResponse getById(UUID tenantId, UUID sellerId) {
        Seller seller = findSellerOrThrow(sellerId, tenantId);
        return toResponse(seller);
    }

    @Transactional(readOnly = true)
    public Page<SellerResponse> list(UUID tenantId, String search, SellerStatus status, Pageable pageable) {
        Page<Seller> sellers;

        if (search != null && !search.isBlank()) {
            sellers = status != null
                    ? sellerRepository.searchByTenantIdAndStatus(tenantId, status, search.trim(), pageable)
                    : sellerRepository.searchByTenantId(tenantId, search.trim(), pageable);
        } else {
            sellers = status != null
                    ? sellerRepository.findAllByTenantIdAndStatus(tenantId, status, pageable)
                    : sellerRepository.findAllByTenantId(tenantId, pageable);
        }

        return sellers.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<SellerResponse> listByUnit(UUID tenantId, UUID unitId) {
        return sellerUnitAssignmentRepository.findAllByUnitId(unitId).stream()
                .map(a -> a.getSeller())
                .filter(s -> s.getTenant().getId().equals(tenantId))
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public SellerResponse update(UUID tenantId, UUID sellerId, UpdateSellerRequest request) {
        Seller seller = findSellerOrThrow(sellerId, tenantId);

        if (request.cargo() != null) seller.setCargo(blankToNull(request.cargo()));
        if (request.notifyEmail() != null) seller.setNotifyEmail(request.notifyEmail());
        if (request.notifyWhatsapp() != null) seller.setNotifyWhatsapp(request.notifyWhatsapp());

        seller = sellerRepository.save(seller);
        return toResponse(seller);
    }

    @Transactional
    public SellerResponse changeStatus(UUID tenantId, UUID sellerId, ChangeSellerStatusRequest request) {
        Seller seller = findSellerOrThrow(sellerId, tenantId);

        SellerStatus oldStatus = seller.getStatus();
        validateStatusTransition(oldStatus, request.status());

        if (request.status() == SellerStatus.INACTIVE || request.status() == SellerStatus.VACATION) {
            // Remove from round-robin in all units
            List<SellerUnitAssignment> assignments = sellerUnitAssignmentRepository.findAllBySellerId(sellerId);
            for (SellerUnitAssignment assignment : assignments) {
                assignment.setRoundRobinPosition(null);
                sellerUnitAssignmentRepository.save(assignment);
            }
            seller.setDeactivatedAt(OffsetDateTime.now());
            seller.setDeactivationReason(request.reason());
        } else if (request.status() == SellerStatus.ACTIVE) {
            // Re-add to round-robin in all units
            List<SellerUnitAssignment> assignments = sellerUnitAssignmentRepository.findAllBySellerId(sellerId);
            for (SellerUnitAssignment assignment : assignments) {
                int nextPosition = sellerUnitAssignmentRepository.findMaxRoundRobinPositionByUnitId(assignment.getUnit().getId()) + 1;
                assignment.setRoundRobinPosition(nextPosition);
                sellerUnitAssignmentRepository.save(assignment);
            }
            seller.setDeactivatedAt(null);
            seller.setDeactivationReason(null);
        }

        seller.setStatus(request.status());
        seller = sellerRepository.save(seller);

        eventPublisher.publishEvent(new SellerStatusChangedEvent(
                seller.getId(), oldStatus, request.status(), tenantId));

        return toResponse(seller);
    }

    /**
     * Máquina de estados do vendedor: de ACTIVE sai para INACTIVE/VACATION; INACTIVE/VACATION voltam
     * para ACTIVE (e VACATION pode ser desligado direto). Rejeita no-op (mesmo→mesmo, que reembaralhava
     * a fila) e transições sem sentido, no padrão validateStatusTransition dos demais services.
     */
    private void validateStatusTransition(SellerStatus current, SellerStatus next) {
        boolean valid = switch (current) {
            case ACTIVE -> next == SellerStatus.INACTIVE || next == SellerStatus.VACATION;
            case INACTIVE -> next == SellerStatus.ACTIVE;
            case VACATION -> next == SellerStatus.ACTIVE || next == SellerStatus.INACTIVE;
        };
        if (!valid) {
            throw new IllegalArgumentException(
                    "Transição de status inválida: " + current + " → " + next);
        }
    }

    @Transactional
    public SellerResponse updateUnits(UUID tenantId, UUID sellerId, UpdateSellerUnitsRequest request) {
        Seller seller = findSellerOrThrow(sellerId, tenantId);

        // Validate all units belong to the tenant
        List<Unit> units = request.unitIds().stream()
                .map(unitId -> unitRepository.findByIdAndTenantId(unitId, tenantId)
                        .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada: " + unitId)))
                .toList();

        // Remove existing assignments — flush força os DELETEs ANTES dos INSERTs abaixo. Sem isto, para
        // seller não-ACTIVE (que pula o findMax... que auto-flushava), o Hibernate emitiria os INSERTs
        // dos mesmos pares (seller, unit) antes dos DELETEs no commit → viola UNIQUE(seller_id, unit_id).
        sellerUnitAssignmentRepository.deleteAllBySellerId(sellerId);
        sellerUnitAssignmentRepository.flush();

        // Create new assignments
        for (Unit unit : units) {
            int nextPosition = seller.getStatus() == SellerStatus.ACTIVE
                    ? sellerUnitAssignmentRepository.findMaxRoundRobinPositionByUnitId(unit.getId()) + 1
                    : 0;

            SellerUnitAssignment assignment = SellerUnitAssignment.builder()
                    .seller(seller)
                    .unit(unit)
                    .roundRobinPosition(seller.getStatus() == SellerStatus.ACTIVE ? nextPosition : null)
                    .build();
            sellerUnitAssignmentRepository.save(assignment);
        }

        syncUserUnitAccess(tenantId, seller.getUser(), units);

        return toResponse(seller);
    }

    // --- Private helpers ---

    /*
     * Espelho do UserUnitService: a lotação (seller_unit_assignments) e o acesso
     * (user_unit_assignments → claim unit_ids) andam juntos. Sem isto, mover o vendedor de unidade
     * por aqui o deixava com acesso à unidade antiga.
     */
    private void syncUserUnitAccess(UUID tenantId, User user, List<Unit> units) {
        Set<UUID> target = units.stream().map(Unit::getId).collect(Collectors.toSet());
        Set<UUID> current = new HashSet<>();
        for (UserUnitAssignment access : userUnitAssignmentRepository.findAllByUserIdAndTenantId(user.getId(), tenantId)) {
            UUID unitId = access.getUnit().getId();
            if (target.contains(unitId)) {
                current.add(unitId);
            } else {
                userUnitAssignmentRepository.delete(access);
            }
        }
        for (Unit unit : units) {
            if (current.add(unit.getId())) {
                userUnitAssignmentRepository.save(UserUnitAssignment.builder()
                        .user(user)
                        .unit(unit)
                        .tenantId(tenantId)
                        .build());
            }
        }
    }

    private Tenant findTenantOrThrow(UUID tenantId) {
        return tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));
    }

    private Seller findSellerOrThrow(UUID sellerId, UUID tenantId) {
        return sellerRepository.findByIdAndTenantId(sellerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Vendedor não encontrado"));
    }

    private SellerResponse toResponse(Seller seller) {
        User user = seller.getUser();
        List<UUID> unitIds = sellerUnitAssignmentRepository.findAllBySellerId(seller.getId())
                .stream()
                .map(a -> a.getUnit().getId())
                .toList();
        return new SellerResponse(
                seller.getId(),
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                seller.getStatus(),
                seller.getCargo(),
                unitIds,
                seller.isNotifyEmail(),
                seller.isNotifyWhatsapp(),
                seller.getLastAssignmentAt(),
                seller.getAssignmentCount(),
                seller.getDeactivationReason(),
                seller.getDeactivatedAt(),
                seller.getCreatedAt()
        );
    }
}
