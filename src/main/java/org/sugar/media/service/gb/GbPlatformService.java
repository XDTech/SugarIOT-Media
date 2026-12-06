package org.sugar.media.service.gb;

import org.sugar.media.model.gb.GbPlatformModel;
import org.sugar.media.repository.gb.GbPlatformRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.annotation.Resource;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * (GbPlatform)服务
 *
 * @author Tobin
 * @since 2026-09-11 09:09:00
 */
@Service
public class GbPlatformService {

    @Resource
    private GbPlatformRepo gbPlatformRepo;


    @Transactional
    public GbPlatformModel createGbPlatform(GbPlatformModel gbPlatformModel) {
        return this.gbPlatformRepo.save(gbPlatformModel);
    }

    @Transactional
    public GbPlatformModel updateGbPlatform(GbPlatformModel gbPlatformModel) {
        return this.gbPlatformRepo.save(gbPlatformModel);
    }

    @Transactional
    public void deleteGbPlatform(GbPlatformModel gbPlatformModel) {
        this.gbPlatformRepo.delete(gbPlatformModel);
    }

    @Transactional
    public void deleteGbPlatform(Long id) {
        this.gbPlatformRepo.deleteById(id);
    }


    public Optional<GbPlatformModel> getGbPlatform(Long id) {
        return this.gbPlatformRepo.findById(id);
    }

    // 分页查询
    public Page<GbPlatformModel> getGbPlatformPageList(Integer pi, Integer ps) {
        // Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");
        PageRequest pageRequest = PageRequest.of(pi - 1, ps);

        return this.gbPlatformRepo.findAll(this.genSpecification(), pageRequest);

    }

    public List<GbPlatformModel> getGbPlatformList() {
        // Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");

        return this.gbPlatformRepo.findAll(this.genSpecification());

    }

    private Specification<GbPlatformModel> genSpecification() {
        return (Root<GbPlatformModel> root, CriteriaQuery<?> query, CriteriaBuilder cb) -> {
            /**
             *
             */

            // 用于暂时存放查询条件的集合
            List<Predicate> predicatesList = new ArrayList<>();
            // --------------------------------------------
            // 模糊查询
            /**
             if (!StrUtil.isEmpty(username)) {
             predicatesList.add(cb.like(root.get("username"), "%" + username + "%"));
             }
             if (!StrUtil.isEmpty(status)) {
             predicatesList.add(cb.equal(root.get("status"), UserStatusEnum.valueOf(status)));
             }
             **/
//            predicatesList.add(cb.equal(root.get("deleted"), false));// 查询没有删除的
            Predicate[] p = new Predicate[predicatesList.size()];
            query.where(predicatesList.toArray(p));
            query.orderBy(cb.desc(root.get("createdAt")));
            return query.getGroupRestriction();

        };
    }
}
