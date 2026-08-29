package br.com.starprotecaoai.starprotecaoapi.sinistro.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.infrastructure.StorageService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import br.com.starprotecaoai.starprotecaoapi.shared.util.VehicleDescriptions;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.CreateSinistroRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.DocumentDownload;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.SinistroResponse;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.SinistroResponse.*;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.UpdateSinistroStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.SinistroDocument;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroDocumentRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class SinistroService {

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/png", "image/gif", "image/webp", "application/pdf"
    );

    private final SinistroRepository sinistroRepository;
    private final NumberSequenceRepository numberSequenceRepository;
    private final SinistroDocumentRepository sinistroDocumentRepository;
    private final ContractRepository contractRepository;
    private final SellerRepository sellerRepository;
    private final Optional<StorageService> storageService;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public SinistroService(SinistroRepository sinistroRepository,
                           NumberSequenceRepository numberSequenceRepository,
                           SinistroDocumentRepository sinistroDocumentRepository,
                           ContractRepository contractRepository,
                           SellerRepository sellerRepository,
                           Optional<StorageService> storageService,
                           ApplicationEventPublisher eventPublisher) {
        this.sinistroRepository = sinistroRepository;
        this.numberSequenceRepository = numberSequenceRepository;
        this.sinistroDocumentRepository = sinistroDocumentRepository;
        this.contractRepository = contractRepository;
        this.sellerRepository = sellerRepository;
        this.storageService = storageService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public SinistroResponse create(UUID tenantId, UUID unitId, CreateSinistroRequest request) {
        Contract contract = contractRepository.findByIdAndUnitId(request.contractId(), unitId)
                .orElseThrow(() -> new EntityNotFoundException("Contrato não encontrado"));

        if (contract.getStatus() != ContractStatus.ACTIVE) {
            throw new IllegalArgumentException("Não é possível abrir sinistro em contrato inativo");
        }

        String claimNumber = generateClaimNumber(tenantId);

        Sinistro sinistro = Sinistro.builder()
                .tenant(contract.getTenant())
                .unit(contract.getUnit())
                .contract(contract)
                .customer(contract.getCustomer())
                .vehicle(contract.getVehicle())
                .claimNumber(claimNumber)
                .type(request.type())
                .description(request.description())
                .occurredAt(request.occurredAt())
                .policeReportNumber(request.policeReportNumber())
                .estimatedAmount(request.estimatedAmount())
                .build();

        sinistro = sinistroRepository.save(sinistro);
        return toResponse(sinistro, List.of());
    }

    @Transactional(readOnly = true)
    public Page<SinistroResponse> list(UUID unitId, SinistroStatus status, UUID contractId,
                                        SinistroType type, CustomUserDetails userDetails, Pageable pageable) {
        Specification<Sinistro> spec = DataScopeSpecs.inUnit(unitId);

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySellerViaContract(resolveSellerIdOrThrow(userDetails)));
        }

        if (status != null) {
            spec = spec.and(DataScopeSpecs.withStatus(status));
        }
        if (contractId != null) {
            spec = spec.and(DataScopeSpecs.withContractId(contractId));
        }
        if (type != null) {
            spec = spec.and(DataScopeSpecs.withType(type));
        }

        Page<Sinistro> page = sinistroRepository.findAll(spec, pageable);

        // Documentos buscados em UMA query para toda a página (evita 1 query por sinistro).
        List<UUID> sinistroIds = page.getContent().stream().map(Sinistro::getId).toList();
        Map<UUID, List<SinistroDocument>> docsBySinistro = sinistroIds.isEmpty()
                ? Map.of()
                : sinistroDocumentRepository.findAllBySinistroIdIn(sinistroIds).stream()
                        .collect(Collectors.groupingBy(d -> d.getSinistro().getId()));

        return page.map(s -> toResponse(s, docsBySinistro.getOrDefault(s.getId(), List.of())));
    }

    @Transactional(readOnly = true)
    public SinistroResponse getById(UUID unitId, UUID sinistroId, CustomUserDetails userDetails) {
        Sinistro sinistro = findSinistroScopedOrThrow(sinistroId, unitId, userDetails);
        List<SinistroDocument> docs = sinistroDocumentRepository.findAllBySinistroId(sinistroId);
        return toResponse(sinistro, docs);
    }

    @Transactional
    public SinistroResponse updateStatus(UUID unitId, UUID sinistroId, UpdateSinistroStatusRequest request) {
        Sinistro sinistro = findSinistroOrThrow(sinistroId, unitId);
        SinistroStatus oldStatus = sinistro.getStatus();

        validateStatusTransition(sinistro.getStatus(), request.status());

        switch (request.status()) {
            case APROVADO -> {
                if (request.approvedAmount() == null) {
                    throw new IllegalArgumentException("Valor aprovado é obrigatório ao aprovar sinistro");
                }
                sinistro.setApprovedAmount(request.approvedAmount());
            }
            case NEGADO -> {
                if (request.denialReason() == null || request.denialReason().isBlank()) {
                    throw new IllegalArgumentException("Motivo da negação é obrigatório");
                }
                sinistro.setDenialReason(request.denialReason());
            }
            case PAGO -> sinistro.setPaidAt(OffsetDateTime.now());
            default -> { }
        }

        sinistro.setStatus(request.status());
        sinistro = sinistroRepository.save(sinistro);

        eventPublisher.publishEvent(new SinistroStatusChangedEvent(
                sinistro.getId(),
                sinistro.getClaimNumber(),
                sinistro.getCustomer().getId(),
                sinistro.getCustomer().getName(),
                sinistro.getCustomer().getEmail(),
                sinistro.getCustomer().getPhone(),
                oldStatus,
                request.status(),
                sinistro.getTenant().getId(),
                sinistro.getUnit().getId(),
                // Materializado aqui, dentro da transação: o listener de notificação é @Async e, com
                // open-in-view=false, tocar o vehicle do outro lado estouraria.
                sinistro.getType(),
                sinistro.getOccurredAt(),
                VehicleDescriptions.describe(sinistro.getVehicle()),
                sinistro.getVehicle() != null ? sinistro.getVehicle().getPlate() : null,
                sinistro.getEstimatedAmount(),
                sinistro.getApprovedAmount(),
                sinistro.getDenialReason()));

        List<SinistroDocument> docs = sinistroDocumentRepository.findAllBySinistroId(sinistroId);
        return toResponse(sinistro, docs);
    }

    @Transactional
    public SinistroResponse addDocument(UUID unitId, UUID sinistroId, MultipartFile file,
                                        String description, CustomUserDetails userDetails) {
        Sinistro sinistro = findSinistroScopedOrThrow(sinistroId, unitId, userDetails);

        if (sinistro.getStatus() == SinistroStatus.PAGO || sinistro.getStatus() == SinistroStatus.NEGADO) {
            throw new IllegalArgumentException("Não é possível adicionar documentos a sinistro encerrado");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Tipo de arquivo não permitido. Aceitos: imagens (JPEG, PNG, GIF, WebP) e PDF");
        }

        String subPath = "sinistros/" + sinistroId;
        StorageService storage = storageService
                .orElseThrow(() -> new IllegalStateException("Storage service not configured"));
        String storedPath = storage.store(file, subPath);
        // Compensa o objeto no S3 se o INSERT/commit falhar — sem órfão no bucket.
        storage.deleteOnRollback(storedPath);

        SinistroDocument document = SinistroDocument.builder()
                .sinistro(sinistro)
                .originalFilename(file.getOriginalFilename())
                .storedPath(storedPath)
                .contentType(contentType)
                .fileSize(file.getSize())
                .description(description)
                .build();

        sinistroDocumentRepository.save(document);

        List<SinistroDocument> docs = sinistroDocumentRepository.findAllBySinistroId(sinistroId);
        return toResponse(sinistro, docs);
    }

    @Transactional
    public void deleteDocument(UUID unitId, UUID sinistroId, UUID documentId) {
        Sinistro sinistro = findSinistroOrThrow(sinistroId, unitId);

        // Mesma guarda do addDocument: não deixar apagar as evidências de um sinistro já encerrado
        // (o dossiê que embasou o pagamento/negativa).
        if (sinistro.getStatus() == SinistroStatus.PAGO || sinistro.getStatus() == SinistroStatus.NEGADO) {
            throw new IllegalArgumentException("Não é possível excluir documentos de sinistro encerrado");
        }

        SinistroDocument document = sinistroDocumentRepository.findByIdAndSinistroId(documentId, sinistroId)
                .orElseThrow(() -> new EntityNotFoundException("Document not found"));

        StorageService storage = storageService
                .orElseThrow(() -> new IllegalStateException("Storage service not configured"));
        sinistroDocumentRepository.delete(document);
        // Só apaga do S3 após o commit: rollback mantém banco e arquivo consistentes.
        storage.deleteAfterCommit(document.getStoredPath());
    }

    /**
     * Valida o escopo (unit + seller) ANTES de qualquer acesso ao documento e devolve tudo que o
     * controller precisa num record — sem entidade JPA na API nem query duplicada do documento.
     */
    @Transactional(readOnly = true)
    public DocumentDownload downloadDocument(UUID unitId, UUID sinistroId, UUID documentId, CustomUserDetails userDetails) {
        findSinistroScopedOrThrow(sinistroId, unitId, userDetails);

        SinistroDocument document = sinistroDocumentRepository.findByIdAndSinistroId(documentId, sinistroId)
                .orElseThrow(() -> new EntityNotFoundException("Document not found"));

        Resource resource = storageService
                .orElseThrow(() -> new IllegalStateException("Storage service not configured"))
                .load(document.getStoredPath());

        return new DocumentDownload(resource, document.getOriginalFilename(), document.getContentType());
    }

    // --- Private helpers ---

    private String generateClaimNumber(UUID tenantId) {
        int year = Year.now().getValue();
        long sequence = numberSequenceRepository.nextValue(tenantId, "CLAIM", year);
        return String.format("SIN-%d-%04d", year, sequence);
    }

    private void validateStatusTransition(SinistroStatus current, SinistroStatus target) {
        boolean valid = switch (current) {
            case ABERTO -> target == SinistroStatus.EM_ANALISE;
            case EM_ANALISE -> target == SinistroStatus.APROVADO || target == SinistroStatus.NEGADO;
            case APROVADO -> target == SinistroStatus.PAGO;
            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid status transition from " + current + " to " + target);
        }
    }

    private UUID resolveSellerIdOrThrow(CustomUserDetails userDetails) {
        return sellerRepository.findByUserIdAndTenantId(userDetails.getUserId(), userDetails.getTenantId())
                .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                .getId();
    }

    private Sinistro findSinistroOrThrow(UUID sinistroId, UUID unitId) {
        return sinistroRepository.findByIdAndUnitId(sinistroId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Sinistro not found"));
    }

    /**
     * Carrega o sinistro escopado por unidade e — quando o usuário é SELLER — restrito aos sinistros
     * dos próprios contratos (`ownedBySellerViaContract`), como em {@code getById}. Impede que um
     * SELLER anexe/baixe documentos de sinistros de outros vendedores da mesma unidade.
     */
    private Sinistro findSinistroScopedOrThrow(UUID sinistroId, UUID unitId, CustomUserDetails userDetails) {
        Specification<Sinistro> spec = DataScopeSpecs.<Sinistro>inUnit(unitId)
                .and(DataScopeSpecs.hasId(sinistroId));

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySellerViaContract(resolveSellerIdOrThrow(userDetails)));
        }

        return sinistroRepository.findOne(spec)
                .orElseThrow(() -> new EntityNotFoundException("Sinistro not found"));
    }

    private SinistroResponse toResponse(Sinistro s, List<SinistroDocument> documents) {
        List<DocumentSummary> docSummaries = documents.stream()
                .map(d -> new DocumentSummary(
                        d.getId(),
                        d.getOriginalFilename(),
                        d.getContentType(),
                        d.getFileSize(),
                        d.getDescription(),
                        d.getCreatedAt()
                ))
                .toList();

        return new SinistroResponse(
                s.getId(),
                s.getClaimNumber(),
                s.getType(),
                s.getStatus(),
                new ContractSummary(
                        s.getContract().getId(),
                        s.getContract().getContractNumber()
                ),
                new CustomerSummary(
                        s.getCustomer().getId(),
                        s.getCustomer().getName(),
                        s.getCustomer().getCpf()
                ),
                new VehicleSummary(
                        s.getVehicle().getPlate(),
                        s.getVehicle().getBrand(),
                        s.getVehicle().getModel(),
                        s.getVehicle().getYear()
                ),
                s.getDescription(),
                s.getOccurredAt(),
                s.getPoliceReportNumber(),
                s.getEstimatedAmount(),
                s.getApprovedAmount(),
                s.getDenialReason(),
                s.getPaidAt(),
                docSummaries,
                s.getCreatedAt()
        );
    }
}
