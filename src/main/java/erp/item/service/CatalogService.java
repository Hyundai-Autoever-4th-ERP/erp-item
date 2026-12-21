package erp.item.service;

import erp.item.dto.request.CatalogRequests;
import erp.item.dto.response.CatalogData.CategoryNode;
import erp.item.dto.response.CatalogData.Conversion;
import erp.item.dto.response.CatalogData.Detail;
import erp.item.dto.response.CatalogData.NamedEntry;
import erp.item.dto.response.CatalogData.PriceChange;
import erp.item.dto.response.CatalogData.UnitFactor;
import erp.item.exception.ItemError;
import erp.item.repository.CatalogRepository;
import erp.item.repository.CatalogRepository.ItemUnit;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogService {
    private final CatalogRepository catalogRepository;

    CatalogService(CatalogRepository catalogRepository) {
        this.catalogRepository = catalogRepository;
    }

    public List<CategoryNode> categories() {
        var nodes = new TreeMap<String, CategoryNode>();
        for (String path : catalogRepository.categoryPaths()) {
            // 기존 자유 입력 분류에 빈 구간이 있으면 원래 문자열을 단일 분류로 보존한다.
            if (path.startsWith("/") || path.endsWith("/") || path.contains("//")) {
                nodes.put(path, new CategoryNode(path, null, path));
                continue;
            }
            String parent = null;
            for (String name : path.split("/")) {
                String current = parent == null ? name : parent + "/" + name;
                nodes.putIfAbsent(current, new CategoryNode(current, parent, name));
                parent = current;
            }
        }
        return List.copyOf(nodes.values());
    }

    public CategoryNode saveCategory(String path) {
        CategoryPath.validate(path);
        catalogRepository.saveCategory(path);
        int index = path.lastIndexOf('/');
        return new CategoryNode(path, index < 0 ? null : path.substring(0, index), path.substring(index + 1));
    }

    public List<NamedEntry> manufacturers() {
        return catalogRepository.manufacturers();
    }

    public NamedEntry createManufacturer(String name) {
        return catalogRepository.createManufacturer(name.strip());
    }

    public List<NamedEntry> vehicleModels() {
        return catalogRepository.vehicleModels();
    }

    public NamedEntry createVehicleModel(String name) {
        return catalogRepository.createVehicleModel(name.strip());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Detail detail(String sku) {
        return detail(catalogRepository.findItem(sku, false));
    }

    private Detail detail(ItemUnit item) {
        return new Detail(catalogRepository.manufacturer(item.id()).orElse(null),
                catalogRepository.compatibleModels(item.id()), item.unit(), catalogRepository.unitFactors(item.id()));
    }

    @Transactional
    public Detail replaceAssociations(String sku, CatalogRequests.Associations input) {
        ItemUnit item = catalogRepository.findItem(sku, true);
        catalogRepository.replaceAssociations(item.id(), input.manufacturerId(), input.vehicleModelIds());
        return detail(item);
    }

    @Transactional
    public UnitFactor saveFactor(String sku, CatalogRequests.UnitFactor input) {
        ItemUnit item = catalogRepository.findItem(sku, true);
        String unit = input.unit().strip();
        if (unit.equals(item.unit().strip())) {
            throw ItemError.invalid();
        }
        catalogRepository.saveFactor(item.id(), unit, input.baseQuantity());
        return new UnitFactor(unit, input.baseQuantity());
    }

    public Conversion convert(String sku, String from, String to, BigDecimal quantity) {
        ItemUnit item = catalogRepository.findItem(sku, false);
        List<UnitFactor> factors = catalogRepository.unitFactors(item.id());
        // 기존 부품에는 기준 단위 앞뒤에 공백이 남아 있을 수 있다.
        String baseUnit = item.unit().strip();
        String fromUnit = from.strip();
        String toUnit = to.strip();
        BigDecimal fromFactor = factor(baseUnit, fromUnit, factors);
        BigDecimal toFactor = factor(baseUnit, toUnit, factors);
        BigDecimal result = quantity.multiply(fromFactor).divide(toFactor, 8, RoundingMode.HALF_UP);
        return new Conversion(fromUnit, toUnit, quantity, result);
    }

    private BigDecimal factor(String baseUnit, String unit, List<UnitFactor> factors) {
        if (baseUnit.equals(unit)) {
            return BigDecimal.ONE;
        }
        return factors.stream().filter(factor -> factor.unit().equals(unit)).findFirst()
                .map(UnitFactor::baseQuantity).orElseThrow(ItemError::unknownUnit);
    }

    public List<PriceChange> priceHistory(String sku, int page, int size, boolean includeAudit) {
        if (page < 0 || size < 1 || size > 100) {
            throw ItemError.invalid();
        }
        return catalogRepository.priceHistory(catalogRepository.findItem(sku, false).id(), page, size, includeAudit);
    }
}
