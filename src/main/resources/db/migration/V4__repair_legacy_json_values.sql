-- V3 assigned SQL strings to H2 JSON columns, storing quoted JSON text.
-- Repair only the exact values introduced by V3; preserve later reviewed data.
update knowledge set field_evidence = '{}' FORMAT JSON
where field_evidence = '"{}"' FORMAT JSON;
update knowledge set match_terms = '[]' FORMAT JSON
where match_terms = '"[]"' FORMAT JSON;
update knowledge set match_terms = '["پیش‌نویس"]' FORMAT JSON
where match_terms = '"[\"پیش‌نویس\"]"' FORMAT JSON;
update knowledge set match_terms = '["کارمزد"]' FORMAT JSON
where match_terms = '"[\"کارمزد\"]"' FORMAT JSON;
