-- C09：活动详情仅披露入口可见性，问卷截止时间沿用 opportunity.deadline_at。
CREATE TABLE survey_entry (
    opportunity_id uuid PRIMARY KEY REFERENCES opportunity(id) ON DELETE RESTRICT,
    url varchar(2048) NOT NULL,
    audience text NOT NULL
);
