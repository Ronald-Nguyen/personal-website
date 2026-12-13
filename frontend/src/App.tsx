import { useEffect } from 'react';
import { TooltipProvider } from '@/components/ui/tooltip';
import AskProjectsPage, { isAskProjectsPath } from './components/AskProjectsPage';
import { Footer } from './components/Contact';
import Demos from './components/Demos';
import LegalPageView, { legalPageFor } from './components/LegalPages';
import Projects from './components/Projects';
import Sidebar from './components/Sidebar';

export default function App() {
  const { pathname } = window.location;
  const legalPage = legalPageFor(pathname);
  if (legalPage) return <LegalPageView page={legalPage} />;
  if (isAskProjectsPath(pathname)) return <AskProjectsPage />;
  return <Portfolio />;
}

function Portfolio() {
  // The browser tries the initial #hash jump before React has rendered the sections.
  useEffect(() => {
    const id = decodeURIComponent(window.location.hash.slice(1));
    if (id) document.getElementById(id)?.scrollIntoView();
  }, []);

  return (
    <TooltipProvider delay={250}>
      <a
        href="#main"
        className="sr-only z-50 rounded-md bg-primary px-3 py-2 text-sm font-medium text-primary-foreground focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        Skip to content
      </a>
      <div
        id="top"
        className="mx-auto min-h-screen max-w-6xl px-6 sm:px-10 lg:flex lg:justify-between lg:gap-12 lg:px-12"
      >
        <Sidebar />
        <main id="main" tabIndex={-1} className="pt-6 outline-none lg:w-[54%] lg:py-24">
          <Projects />
          <Demos />
          <Footer />
        </main>
      </div>
    </TooltipProvider>
  );
}
