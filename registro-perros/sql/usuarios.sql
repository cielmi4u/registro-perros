CREATE TABLE usuarios (usuario VARCHAR2(40) PRIMARY KEY, clave_hash VARCHAR2(64) NOT NULL, sal VARCHAR2(32) NOT NULL, rol VARCHAR2(20) NOT NULL, CONSTRAINT ck_usuarios_rol CHECK (rol IN ('visitante','usuario','moderador','admin')));


MERGE INTO usuarios t USING (SELECT 'luis' usuario FROM dual) s ON (t.usuario=s.usuario) WHEN NOT MATCHED THEN INSERT (usuario,clave_hash,sal,rol) VALUES ('luis','c41e541777842e0ae6a3fcb41990a47e83ca77c00dcf7b90a18bfd56a8c3a210','fdf3d9401060865bee213832e3b66264','usuario');

MERGE INTO usuarios t USING (SELECT 'ana' usuario FROM dual) s ON (t.usuario=s.usuario) WHEN NOT MATCHED THEN INSERT (usuario,clave_hash,sal,rol) VALUES ('ana','2dbebedb0ec95ab086db80c3e3173eb329a9445f3fb159057da582b2218acca7','03167aafe915069465259148b9aa4a16','moderador');

MERGE INTO usuarios t USING (SELECT 'dora' usuario FROM dual) s ON (t.usuario=s.usuario) WHEN NOT MATCHED THEN INSERT (usuario,clave_hash,sal,rol) VALUES ('dora','1c6bb914bd9feb9f87d24da16377f1c21740466cfdcf9cada276cad1ed8c129c','7b748a31d639385b86e36f5fb5d27225','admin');
COMMIT;
