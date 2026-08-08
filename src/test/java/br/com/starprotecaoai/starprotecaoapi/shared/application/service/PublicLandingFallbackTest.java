package br.com.starprotecaoai.starprotecaoapi.shared.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.LeadService;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.LandingResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * A landing é por FILIAL, mas quase todo cadastro de marca e medição vive na operadora. O fallback
 * unidade → tenant é resolvido no servidor de propósito: se fosse do front, cada tela que exibisse
 * contato ou disparasse pixel precisaria lembrar da regra, e uma delas esqueceria.
 *
 * <p>O {@code LandingResponse} não expõe qual nível respondeu — a página lê {@code unit.phone} e
 * {@code analytics.metaPixelId} e não sabe (nem precisa saber) de onde vieram.
 */
@ExtendWith(MockitoExtension.class)
class PublicLandingFallbackTest {

    @Mock private UnitRepository unitRepository;
    @Mock private QuotationService quotationService;
    @Mock private LeadService leadService;
    @Mock private VehicleLookupService vehicleLookupService;

    @InjectMocks private PublicQuotationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final String slug = "sorocaba";

    private Unit unitWith(String unitPhone, String unitEmail, String unitPixel, String unitGa) {
        Tenant tenant = new Tenant();
        tenant.setName("Operadora");
        tenant.setPhone("(11) 4000-0000");
        tenant.setEmail("matriz@op.com.br");
        tenant.setMetaPixelId("111111111111111");
        tenant.setGaMeasurementId("G-MATRIZ");

        Unit unit = new Unit();
        unit.setTenant(tenant);
        unit.setSlug(slug);
        unit.setName("Sorocaba");
        unit.setPhone(unitPhone);
        unit.setEmail(unitEmail);
        unit.setMetaPixelId(unitPixel);
        unit.setGaMeasurementId(unitGa);

        when(unitRepository.findActiveBySlugAndActiveTenant(slug, tenantId)).thenReturn(Optional.of(unit));
        return unit;
    }

    @Test
    void filialSemCadastroHerdaContatoEPixelDaOperadora() {
        unitWith(null, null, null, null);

        LandingResponse response = service.getUnitBySlug(tenantId, slug);

        assertThat(response.unit().phone()).isEqualTo("(11) 4000-0000");
        assertThat(response.unit().email()).isEqualTo("matriz@op.com.br");
        assertThat(response.analytics().metaPixelId()).isEqualTo("111111111111111");
        assertThat(response.analytics().gaMeasurementId()).isEqualTo("G-MATRIZ");
    }

    /**
     * O ponto da feature: cada filial roda o próprio anúncio. Com um pixel só por operadora, o custo
     * por lead de cada unidade fica indistinguível e o remarketing mistura cidades.
     */
    @Test
    void filialComCadastroProprioPrevaleceSobreAOperadora() {
        unitWith("(15) 3222-1000", "sorocaba@op.com.br", "999999999999999", "G-SOROCABA");

        LandingResponse response = service.getUnitBySlug(tenantId, slug);

        assertThat(response.unit().phone()).isEqualTo("(15) 3222-1000");
        assertThat(response.unit().email()).isEqualTo("sorocaba@op.com.br");
        assertThat(response.analytics().metaPixelId()).isEqualTo("999999999999999");
        assertThat(response.analytics().gaMeasurementId()).isEqualTo("G-SOROCABA");
    }

    /** Herança é por campo: dá para ter pixel próprio e continuar no telefone da matriz. */
    @Test
    void herancaEPorCampo() {
        unitWith(null, null, "999999999999999", null);

        LandingResponse response = service.getUnitBySlug(tenantId, slug);

        assertThat(response.unit().phone()).isEqualTo("(11) 4000-0000");
        assertThat(response.analytics().metaPixelId()).isEqualTo("999999999999999");
        assertThat(response.analytics().gaMeasurementId()).isEqualTo("G-MATRIZ");
    }

    /**
     * Branco não é valor: a coluna aceita string vazia se alguém a gravar por fora, e "" desligaria o
     * pixel da filial em silêncio em vez de herdar.
     */
    @Test
    void stringEmBrancoNaoConfiguraNada() {
        unitWith("   ", "", "  ", "");

        LandingResponse response = service.getUnitBySlug(tenantId, slug);

        assertThat(response.unit().phone()).isEqualTo("(11) 4000-0000");
        assertThat(response.analytics().metaPixelId()).isEqualTo("111111111111111");
    }

    /** Operadora sem pixel e filial sem pixel: nulo, e a landing não dispara nada. */
    @Test
    void semPixelEmNenhumNivelDevolveNulo() {
        Unit unit = unitWith(null, null, null, null);
        unit.getTenant().setMetaPixelId(null);
        unit.getTenant().setGaMeasurementId(null);

        LandingResponse response = service.getUnitBySlug(tenantId, slug);

        assertThat(response.analytics().metaPixelId()).isNull();
        assertThat(response.analytics().gaMeasurementId()).isNull();
    }
}
