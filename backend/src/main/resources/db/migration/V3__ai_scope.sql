ALTER TABLE ai_results DROP CONSTRAINT ai_results_session_id_team_id_fkey;
ALTER TABLE ai_results ADD FOREIGN KEY (session_id) REFERENCES evaluation_sessions;
ALTER TABLE ai_results ADD FOREIGN KEY (team_id) REFERENCES teams;
