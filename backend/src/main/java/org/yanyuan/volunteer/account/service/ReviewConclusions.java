package org.yanyuan.volunteer.account.service;

import java.util.List;
import org.yanyuan.volunteer.account.dto.OrganizerApplication;

/** 由治理模块批量提供已审核申请的处置结论。 */
public interface ReviewConclusions {
    List<OrganizerApplication> attach(List<OrganizerApplication> items);
}
