/** Screens of the app, by route. Some of them arrive with later use cases. */
export const paths = {
  login: '/',
  inbox: '/caixa-de-tarefas',
  newRequest: '/novo-pedido',
  /** The form of a request just started, by its reference (UC13) */
  requestForm: (reference: string) => `/novo-pedido/${encodeURIComponent(reference)}`,
  workflows: '/workflows',
  designer: '/workflows/criar',
  /** A request, by its reference (UC17) */
  request: (reference: string) => `/pedidos/${encodeURIComponent(reference)}`,
  /** A request that came back to its requester, to correct it and send it again (UC20) */
  correction: (reference: string) => `/pedidos/${encodeURIComponent(reference)}/corrigir`,
} as const
