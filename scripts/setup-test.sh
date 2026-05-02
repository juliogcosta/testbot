#!/bin/bash
# Script de setup obrigatório para todos os testes
# Executar sempre antes de iniciar qualquer teste

echo "=== Setup Obrigatório para Testes ==="
echo ""

echo "[1/8] Login..."
curl -i -X POST http://localhost:8060/auth/login -H "Content-Type: application/json" -d '{"username":"juliogcosta","password":"1q2w3e4rT%6y"}'
echo ""
echo ""

echo "[2/8] Carregando especificações de entidades para projecao de atendimento..."
curl -X POST http://localhost:8060/specs/load -H "Content-Type: application/json" -d '{"writeModelKey":"9d77f828-5e8c-4807-b554-5a29e85fc37f","readModelKey":"9d77f828-5e8c-4807-b554-5a29e85fc37f"}'
echo ""
echo ""

echo "[3/8] Carregando especificações de processo ..."
curl -X POST http://localhost:8060/maestro/mappings/load -H "Content-Type: application/json" -d '{"tenantPid": "42f6145z-231y-4af3-9513-4ea11545fe6k"}'
echo ""
echo ""

echo "[4/8] Registrando overrides para 'solicitar'..."
curl -X POST http://localhost:8060/commands/overrides -H "Content-Type: application/json" -d '{"tenantId":"9d77f828-5e8c-4807-b554-5a29e85fc37f","queryTenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c","orgName":"yc","projectName":"ecomigo","boundedContext":"assistencia","aggregateName":"atendimento","commandName":"solicitar","overrides":{"tipodeocorrencia":"Pneu furado","cliente":{"_isReference":true,"id":"","nome":"","docfiscal":{"tipo":"","doc":""}},"servico":{"_isReference":true,"id":"","nome":"","certificacaoiso":""},"veiculo":{"_isReference":false,"placa":"ABC1234","modelo":"Fiat Uno"}},"description":"Múltiplos overrides para testes"}'
echo ""
echo ""

echo "[5/8] Registrando overrides para 'ajustar'..."
curl -X POST http://localhost:8060/commands/overrides -H "Content-Type: application/json" -d '{"tenantId":"9d77f828-5e8c-4807-b554-5a29e85fc37f","queryTenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c","orgName":"yc","projectName":"ecomigo","boundedContext":"assistencia","aggregateName":"atendimento","commandName":"ajustar","overrides":{"prestador":{"_isReference":true,"docfiscal":{"tipo":"","doc":""},"nome":"","id":""},"origem":{"_isReference":false,"tipo":"COMERCIAL","cidade":"MACAE","estado":"RJ","complemento":"","numero":"41","logradouro":"santa quitéria","bairro":"Higienópolis","cep":"59000101"}},"description":"Múltiplos overrides para testes"}'
echo ""
echo ""

echo "[6/8] Registrando overrides para 'ocorrencia'..."
#curl -X POST http://localhost:8060/commands/overrides -H "Content-Type: application/json" -d '{"tenantId":"9d77f828-5e8c-4807-b554-5a29e85fc37f","queryTenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c","orgName":"yc","projectName":"ecomigo","boundedContext":"assistencia","aggregateName":"atendimento","commandName":"ocorrencia","overrides":{"ocorrencias":["Ocorrência de teste registrada automaticamente pelo exp-robot"]},"description":"Override para comando ocorrencia - array de strings"}'
curl -X POST http://localhost:8060/commands/overrides -H "Content-Type: application/json" -d '{"tenantId":"9d77f828-5e8c-4807-b554-5a29e85fc37f","queryTenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c","orgName":"yc","projectName":"ecomigo","boundedContext":"assistencia","aggregateName":"atendimento","commandName":"ocorrencia","overrides":{"ocorrencias":[{"ocorrencia":"Test 1"},{"ocorrencia":"Test 2"}]},"description":"Override para comando ocorrencia - array de strings"}'
echo ""
echo ""

echo "[7/8] Carregando especificações de entidades para suporte ..."
curl -X POST http://localhost:8060/entities/schemas/load -H "Content-Type: application/json" -d '{"schemaKey":"ENGINE:persistence:SETUP-TO:38d3c643-4e7f-379b-88bd-8e450e40961c","tenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c"}'
echo ""
echo ""

echo "[8/8] Registrando overrides para entidades (cliente, prestador)..."
curl -X POST http://localhost:8060/entities/overrides -H "Content-Type: application/json" -d '{"tenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c","entityName":"cliente","description":"Formatos JSONB para entidade cliente","overrides":{"telefone":{"tipo":"escritorio","numero":"98888 0000","ddd":"84"},"whatsapp":{"tipo":"celular","numero":"99999 1111","ddd":"84"},"docfiscal":{"tipo":"CNPJ","doc":"47.202.300/0001-01"},"endereco":{"tipo":"comercial","cidade":"natal","estado":"rn","complemento":"","numero":"279","logradouro":"georgino avelino","bairro":"santos reis","cep":"59000-111"}}}'
echo ""
curl -X POST http://localhost:8060/entities/overrides -H "Content-Type: application/json" -d '{"tenantId":"38d3c643-4e7f-379b-88bd-8e450e40961c","entityName":"prestador","description":"Formatos JSONB para entidade prestador","overrides":{"telefone":{"tipo":"comercial","numero":"97777 5555","ddd":"84"},"docfiscal":{"tipo":"CPF","doc":"123.456.789-00"},"endereco":{"tipo":"residencial","cidade":"natal","estado":"rn","complemento":"Apt 101","numero":"500","logradouro":"av. bernardo vieira","bairro":"tirol","cep":"59020-000"}}}'
echo ""
echo ""

echo "=== Setup Completo ==="
