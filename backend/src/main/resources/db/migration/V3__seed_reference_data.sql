-- =============================================================
-- V3: default application settings (configuration, not business data)
-- =============================================================
INSERT INTO sys_setting (setting_key, setting_value, category, value_type, description, updated_by, updated_at) VALUES
 ('client.corporation.name',      'STRIDES PH CORP', 'BUSINESS', 'STRING',  'IQVIA corporation name that represents the client (Strides)', 'system', NOW()),
 ('analytics.growth.band.pct',    '10',              'ANALYTICS','NUMBER',  'YoY change (%) above/below which a record is GROWING/DECLINING', 'system', NOW()),
 ('analytics.anomaly.zscore',     '2.5',             'ANALYTICS','NUMBER',  'Monthly z-score threshold for anomaly detection', 'system', NOW()),
 ('analytics.anomaly.min.sales',  '100000',          'ANALYTICS','NUMBER',  'Minimum MAT sales ($) of a series before anomalies are reported', 'system', NOW()),
 ('analytics.mom.swing.pct',      '50',              'ANALYTICS','NUMBER',  'Month-on-month swing (%) reported as anomaly', 'system', NOW()),
 ('ai.external.data.sharing',     'false',           'AI',       'BOOLEAN', 'Allow sending aggregated client data to the external AI provider. Off by default.', 'system', NOW()),
 ('ai.insights.auto.generate',    'true',            'AI',       'BOOLEAN', 'Generate insights automatically after a batch is published', 'system', NOW()),
 ('security.session.timeout.min', '30',              'SECURITY', 'NUMBER',  'Idle minutes before the UI signs the user out', 'system', NOW()),
 ('import.max.file.mb',           '50',              'IMPORT',   'NUMBER',  'Maximum upload size in MB', 'system', NOW());
