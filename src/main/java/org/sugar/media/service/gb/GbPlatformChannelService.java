package org.sugar.media.service.gb;

import org.sugar.media.model.gb.GbPlatformChannelModel;
import org.sugar.media.repository.gb.GbPlatformChannelRepo;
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
 * (GbPlatformChannel)服务
 *
 * @author Tobin
 * @since 2026-09-13 12:24:56
 */
@Service
public class GbPlatformChannelService {

    @Resource
    private GbPlatformChannelRepo gbPlatformChannelRepo;


    @Transactional
    public GbPlatformChannelModel createGbPlatformChannel(GbPlatformChannelModel gbPlatformChannelModel) {
        return this.gbPlatformChannelRepo.save(gbPlatformChannelModel);
    }

    @Transactional
    public GbPlatformChannelModel updateGbPlatformChannel(GbPlatformChannelModel gbPlatformChannelModel) {
        return this.gbPlatformChannelRepo.save(gbPlatformChannelModel);
    }

    @Transactional
    public void deleteGbPlatformChannel(GbPlatformChannelModel gbPlatformChannelModel) {
        this.gbPlatformChannelRepo.delete(gbPlatformChannelModel);
    }

    @Transactional
    public void deleteGbPlatformChannel(Long id) {
        this.gbPlatformChannelRepo.deleteById(id);
    }


    public Optional<GbPlatformChannelModel> getGbPlatformChannel(Long id) {
        return this.gbPlatformChannelRepo.findById(id);
    }

    // 分页查询
    public Page<GbPlatformChannelModel> getGbPlatformChannelPageList(Integer pi, Integer ps) {
        // Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");
        PageRequest pageRequest = PageRequest.of(pi - 1, ps);

        return this.gbPlatformChannelRepo.findAll(this.genSpecification(), pageRequest);

    }

    public List<GbPlatformChannelModel> getGbPlatformChannelList() {
        // Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");

        return this.gbPlatformChannelRepo.findAll(this.genSpecification());

    }

    private Specification<GbPlatformChannelModel> genSpecification() {
        return (Root<GbPlatformChannelModel> root, CriteriaQuery<?> query, CriteriaBuilder cb) -> {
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
