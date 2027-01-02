CREATE TABLE decision_opportunity (
    decision_id uuid NOT NULL REFERENCES decision(id),
    opportunity_id uuid NOT NULL REFERENCES opportunity(id),
    PRIMARY KEY (decision_id, opportunity_id)
);
CREATE INDEX decision_opportunity_target ON decision_opportunity(opportunity_id);
