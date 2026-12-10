import { Navigate, Route, Routes } from 'react-router'
import { SignedIn } from './components/SignedIn'
import { DesignerPage } from './pages/DesignerPage'
import { InboxPage } from './pages/InboxPage'
import { LoginPage } from './pages/LoginPage'
import { NewRequestPage } from './pages/NewRequestPage'
import { RequestFormPage } from './pages/RequestFormPage'
import { RequestPage } from './pages/RequestPage'
import { WorkflowsPage } from './pages/WorkflowsPage'
import { paths } from './routes'

/** The screens arrive one use case at a time; the prototype they come from is on prototype/frontend (apps/web/README.md). */
export function App() {
  return (
    <Routes>
      <Route path={paths.login} element={<LoginPage />} />
      <Route element={<SignedIn />}>
        <Route path={paths.inbox} element={<InboxPage />} />
        <Route path="/pedidos/:reference" element={<RequestPage />} />
        <Route path="/pedidos/:reference/corrigir" element={<RequestFormPage correcting />} />
        <Route path={paths.newRequest} element={<NewRequestPage />} />
        <Route path="/novo-pedido/:reference" element={<RequestFormPage />} />
        <Route path={paths.workflows} element={<WorkflowsPage />} />
        <Route path={paths.designer} element={<DesignerPage />} />
        <Route path={`${paths.designer}/:id`} element={<DesignerPage />} />
      </Route>
      <Route path="*" element={<Navigate to={paths.login} replace />} />
    </Routes>
  )
}
