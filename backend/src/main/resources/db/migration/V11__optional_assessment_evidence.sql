ALTER TABLE assessment_items ALTER COLUMN evidence_id DROP NOT NULL;
ALTER TABLE deliverables ADD UNIQUE (team_id,id);
ALTER TABLE evidence ALTER COLUMN created_by DROP NOT NULL;
ALTER TABLE evidence ADD COLUMN deliverable_id bigint UNIQUE;
ALTER TABLE evidence ADD FOREIGN KEY (team_id,deliverable_id) REFERENCES deliverables(team_id,id);
ALTER TABLE evidence ADD CHECK (created_by IS NOT NULL OR deliverable_id IS NOT NULL);

INSERT INTO evidence(team_id,title,notes,deliverable_id)
SELECT team_id,title,'提出物を参照',id FROM deliverables;

CREATE VIEW assessment_evidence_catalog AS
SELECT e.id,e.team_id,coalesce(d.title,e.title) title,
       coalesce(d.source_url,e.source_url) source_url,e.notes,e.created_by,e.created_at,
       e.deliverable_id,d.file_name
FROM evidence e LEFT JOIN deliverables d ON d.id=e.deliverable_id AND d.team_id=e.team_id;
