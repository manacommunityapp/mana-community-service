package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.AccountDto;
import com.manacommunity.api.cfbos.accounting.dto.AccountTreeNodeDto;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.AccountGroup;
import com.manacommunity.api.cfbos.accounting.repository.AccountGroupRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChartOfAccountsService {

    private final AccountRepository accountRepository;
    private final AccountGroupRepository accountGroupRepository;

    @Transactional(readOnly = true)
    public List<AccountTreeNodeDto> getAccountTree(Long communityId) {
        List<Account> accounts = accountRepository.findByCommunityIdAndIsActiveTrue(communityId).stream()
                .sorted(Comparator.comparing(Account::getCode)).toList();
        Map<Long, List<Account>> childrenOf = accounts.stream().filter(account -> account.getParentAccount() != null)
                .collect(Collectors.groupingBy(account -> account.getParentAccount().getId()));
        Set<Long> listed = accounts.stream().map(Account::getId).collect(Collectors.toSet());
        // An account under a closed or shared one still has to show up.
        return accounts.stream()
                .filter(account -> account.getParentAccount() == null || !listed.contains(account.getParentAccount().getId()))
                .map(root -> buildTreeNode(root, childrenOf)).toList();
    }

    @Transactional(readOnly = true)
    public AccountDto getAccount(Long id) {
        Account account = accountRepository.findById(id)
                .filter(found -> AccessRules.isCallersSociety(found.getCommunityId()))
                .orElseThrow(() -> new CfbosResourceNotFoundException("Account", id));
        return toDto(account);
    }

    @Transactional
    public AccountDto createAccount(AccountDto dto, Long communityId) {
        if (accountRepository.findByCommunityIdAndCode(communityId, dto.getCode()).isPresent()) {
            throw new CfbosException("There is already an account with the code " + dto.getCode() + ".");
        }
        Account parent = dto.getParentAccountId() != null
                ? accountRepository.findById(dto.getParentAccountId())
                        .filter(found -> communityId.equals(found.getCommunityId()))
                        .orElseThrow(() -> new CfbosResourceNotFoundException("Account", dto.getParentAccountId()))
                : null;

        AccountGroup accountGroup;
        if (parent != null) {
            accountGroup = parent.getAccountGroup();
        } else if (dto.getAccountGroupId() != null) {
            accountGroup = accountGroupRepository.findById(dto.getAccountGroupId())
                    .orElseThrow(() -> new CfbosResourceNotFoundException("AccountGroup", dto.getAccountGroupId()));
        } else {
            throw new CfbosException("Either parentAccountId or accountGroupId is required");
        }

        Account account = Account.builder()
                .communityId(communityId)
                .code(dto.getCode())
                .name(dto.getName())
                .accountType(dto.getAccountType())
                .parentAccount(parent)
                .accountGroup(accountGroup)
                .isSystemAccount(dto.getIsSystemAccount() != null ? dto.getIsSystemAccount() : false)
                .isBankAccount(dto.getIsBankAccount() != null ? dto.getIsBankAccount() : false)
                .description(dto.getDescription())
                .build();

        return toDto(accountRepository.save(account));
    }

    private AccountTreeNodeDto buildTreeNode(Account account, Map<Long, List<Account>> childrenOf) {
        List<Account> children = childrenOf.getOrDefault(account.getId(), List.of());
        return AccountTreeNodeDto.builder()
                .id(account.getId())
                .code(account.getCode())
                .name(account.getName())
                .accountType(account.getAccountType())
                .currentBalance(account.getCurrentBalance())
                .isSystemAccount(account.getIsSystemAccount())
                .children(children.stream().map(child -> buildTreeNode(child, childrenOf)).toList())
                .build();
    }

    private AccountDto toDto(Account e) {
        return AccountDto.builder()
                .id(e.getId()).code(e.getCode()).name(e.getName())
                .accountType(e.getAccountType())
                .accountGroupName(e.getAccountGroup() != null ? e.getAccountGroup().getName() : null)
                .accountGroupId(e.getAccountGroup() != null ? e.getAccountGroup().getId() : null)
                .parentAccountId(e.getParentAccount() != null ? e.getParentAccount().getId() : null)
                .isSystemAccount(e.getIsSystemAccount())
                .isBankAccount(e.getIsBankAccount())
                .isActive(e.getIsActive())
                .openingBalance(e.getOpeningBalance())
                .currentBalance(e.getCurrentBalance())
                .description(e.getDescription())
                .build();
    }
}
