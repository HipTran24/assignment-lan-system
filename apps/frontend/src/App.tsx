import { BrowserRouter, Routes, Route } from 'react-router-dom';
import LiveSubmissions from './features/submissions/LiveSubmissions';
import LiveAssignment from './features/assignments/LiveAssignment';
import LiveClass from './features/classes/LiveClass';
import { EmptyState, LoadingSkeleton } from './components/ui-kit';
import { lazy, Suspense } from 'react';
import './preview/lists.css';

const PreviewApp =
  import.meta.env.VITE_USE_MOCK === 'false'
    ? null
    : lazy(() => import('./preview/PreviewApp'));

export default function App() {
  if (PreviewApp)
    return (
      <Suspense fallback={<LoadingSkeleton />}>
        <PreviewApp />
      </Suspense>
    );
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/classes/:classId" element={<LiveClass />} />
        <Route path="/assignments/:assignmentId" element={<LiveAssignment />} />
        <Route
          path="/assignments/:assignmentId/submissions"
          element={<LiveSubmissions />}
        />
        <Route
          path="*"
          element={<EmptyState>Trang này chưa được tích hợp.</EmptyState>}
        />
      </Routes>
    </BrowserRouter>
  );
}
