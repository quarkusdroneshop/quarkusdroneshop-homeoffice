-- サービスの既定のクラスタを、今の配置に合わせる (V2 の初期値は、古い割り当てだった)
UPDATE app_settings
SET service_cluster = '{"Web":"a-cluster","Counter":"a-cluster","QDCA10":"b-cluster","QDCA10Pro":"b-cluster","Inventory":"b-cluster","ProductionControl":"b-cluster","Homeoffice":"c-cluster","HomeofficUI":"c-cluster","CustomerUI":"c-cluster"}'
WHERE id = 1;
