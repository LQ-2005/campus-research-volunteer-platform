package org.yanyuan.volunteer.application.service;

import java.util.Set;
import org.yanyuan.volunteer.account.service.AccountAccess.Applicant;

// APP-01、INV-03、WL-01 共用的资格核对策略。
public final class EligibilityPolicy {
    private static final Set<String> GENERAL = Set.of("不限", "无", "在校生", "本校在读学生");

    private EligibilityPolicy() {}

    // 当前模板的资格要求为自由文本。只接受可与完整档案核对的条件，不根据报名表自填值授权。
    public static boolean checkEligibility(Applicant applicant, String requirement) {
        if (requirement == null || requirement.isBlank()) return true;
        String value = requirement.strip();
        if (GENERAL.contains(value)) return true;
        return value.equals(applicant.grade()) || value.equals(applicant.major()) || value.equals(applicant.className())
                || value.equals("年级：" + applicant.grade()) || value.equals("专业：" + applicant.major())
                || value.equals("班级：" + applicant.className());
    }
}
