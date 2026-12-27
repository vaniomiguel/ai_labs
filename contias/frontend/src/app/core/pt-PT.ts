export const copy = {
  title: 'Faturas', manual: 'Registar fatura', upload: 'Carregar fatura',
  empty: 'Ainda não há faturas', start: 'Registe os dados manualmente ou carregue um PDF ou uma imagem.',
  previous: 'Anterior', next: 'Seguinte', page: 'Página', loading: 'A carregar…', retry: 'Tentar novamente',
  back: 'Voltar às faturas', detail: 'Detalhes da fatura', edit: 'Editar fatura', delete: 'Eliminar',
  accept: 'Aceitar', review: 'Rever fatura',
  confirm: 'Eliminar esta fatura?', warning: 'Esta ação é permanente e elimina também o ficheiro associado.',
  save: 'Guardar', saving: 'A guardar…', cancel: 'Cancelar', download: 'Descarregar',
  remove: 'Remover ficheiro', undo: 'Manter original', choose: 'Selecionar ficheiro',
  fields: {
    issuer: 'Nome do emitente', issueDate: 'Data de emissão', total: 'Valor total (€)',
    number: 'Número da fatura', taxId: 'Identificação fiscal do emitente', categories: 'Categorias',
    description: 'Descrição', file: 'Ficheiro da fatura', extractText: 'Texto extraído'
  },
  short: {issuer: 'Emitente', number: 'N.º da fatura', date: 'Emissão', total: 'Total', file: 'Ficheiro'},
  invoice: 'Dados da fatura', document: 'Documento', none: 'Sem ficheiro',
  categoryHint: 'Escolha uma ou mais categorias.', required: 'Os campos com * são obrigatórios.',
  reviewRequired: 'Para guardar, indique o emitente. Para aceitar, preencha os campos com *.',
  suggestedCategory: 'Sugestão da IA · Adicionar',
  classifying: 'A identificar categorias…',
  classificationWarning: 'Não foi possível sugerir categorias. Pode selecioná-las manualmente.',
  categorySearch: 'Pesquisar categorias por nome ou código',
  noCategories: 'Não foram encontradas categorias.',
  textHint: 'Reveja ou introduza o texto da fatura.', formats: 'PDF, JPEG, PNG ou WebP · até',
  extract: 'Extrair texto', extracting: 'A extrair texto…',
  uploaded: 'Fatura recebida', queued: 'A fatura entrou na fila de processamento. Pode continuar a trabalhar ou carregar outra fatura.',
  status: { WAITING: 'Em espera', PROCESSING: 'Em processamento', TO_REVIEW: 'Por rever', ACCEPTED: 'Aceite' },
  all: 'Todas', pending: 'Pendentes', noPending: 'Não há faturas pendentes.',
  state: 'Estado', lastSaved: 'Última gravação',
  processingError: {
    OCR: 'Falha na extração de texto (OCR)',
    AI: 'Falha no preenchimento por IA',
    PROCESSING: 'Falha no processamento'
  },
  recovery: 'Pode tentar novamente ou editar a fatura manualmente. A nova tentativa só preenche campos vazios.',
  pendingMessage: 'A fatura ainda não está disponível. Aguarde o fim do processamento.',
  replaceText: 'Substituir o texto atual pelo texto extraído do ficheiro?',
  extractionWarning: 'Não foi possível extrair o texto. Pode guardar a fatura e tentar novamente mais tarde.',
  one: 'Um documento por fatura.',
  badFile: 'Escolha um PDF, JPEG, PNG ou WebP válido.', size: 'O ficheiro excede o limite permitido.',
  invalid: 'Verifique os campos assinalados.', missing: 'Não foi possível encontrar a fatura.',
  failed: 'Não foi possível concluir o pedido. Tente novamente.',
  errors: {
    issueDate: 'Indique uma data válida.', total: 'Use um valor positivo com até duas casas decimais.',
    issuer: 'Indique o nome do emitente.', description: 'Preencha a descrição.',
    categories: 'Selecione pelo menos uma categoria válida.', taxId: 'Use apenas letras e algarismos.',
    file: 'Escolha um ficheiro.'
  }
};
