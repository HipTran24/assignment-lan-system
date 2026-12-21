import { EmptyState } from './components/ui-kit';
import PreviewApp from './preview/PreviewApp';

export default function App() {
  if (import.meta.env.VITE_USE_MOCK === 'false') {
    return (
      <EmptyState>
        Trang mẫu cần VITE_USE_MOCK=true. Chưa kết nối API.
      </EmptyState>
    );
  }
  return <PreviewApp />;
}
