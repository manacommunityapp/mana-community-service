package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.entity.LedgerCustomer;
import com.manacommunity.api.finance.repository.LedgerCustomerRepository;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class LedgerCustomerService {

    private final LedgerCustomerRepository repo;

    public List<LedgerCustomer> getAll() {
        return getAll(null);
    }

    @Transactional(readOnly = true)
    public List<LedgerCustomer> getAll(Long explicitCommunityId) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        return repo.findByCommunityIdOrderByNameAsc(communityId);
    }

    @Transactional
    public LedgerCustomer create(LedgerCustomer in) {
        return create(in, null);
    }

    @Transactional
    public LedgerCustomer create(LedgerCustomer in, Long explicitCommunityId) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        in.setId(null);
        in.setCommunityId(communityId);
        return repo.save(in);
    }

    @Transactional
    public LedgerCustomer update(Long id, LedgerCustomer in) {
        return update(id, in, null);
    }

    @Transactional
    public LedgerCustomer update(Long id, LedgerCustomer in, Long explicitCommunityId) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        LedgerCustomer c = repo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("LedgerCustomer", id));
        c.setName(in.getName());
        c.setEmail(in.getEmail());
        c.setPhone(in.getPhone());
        c.setGstType(in.getGstType());
        c.setGstin(in.getGstin());
        c.setCurrency(in.getCurrency());
        c.setOpeningBalance(in.getOpeningBalance());
        c.setBalanceType(in.getBalanceType());
        c.setStartsFrom(in.getStartsFrom());
        c.setBillAddr1(in.getBillAddr1());
        c.setBillAddr2(in.getBillAddr2());
        c.setBillCity(in.getBillCity());
        c.setBillState(in.getBillState());
        c.setBillCountry(in.getBillCountry());
        c.setBillZipcode(in.getBillZipcode());
        c.setShipAddr1(in.getShipAddr1());
        c.setShipAddr2(in.getShipAddr2());
        c.setShipCity(in.getShipCity());
        c.setShipState(in.getShipState());
        c.setShipCountry(in.getShipCountry());
        c.setShipZipcode(in.getShipZipcode());
        return repo.save(c);
    }

    @Transactional
    public void delete(Long id) {
        delete(id, null);
    }

    @Transactional
    public void delete(Long id, Long explicitCommunityId) {
        Long communityId = ErpTenantGuard.resolveActiveCommunityId(explicitCommunityId);
        if (!repo.existsByIdAndCommunityId(id, communityId)) throw new ResourceNotFoundException("LedgerCustomer", id);
        repo.deleteById(id);
    }
}
