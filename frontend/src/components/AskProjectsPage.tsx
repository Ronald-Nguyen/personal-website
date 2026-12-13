import { ArrowLeftIcon } from 'lucide-react';
import { useEffect } from 'react';
import { TooltipProvider } from '@/components/ui/tooltip';
import { profile } from '@/profile';
import AskProjects from './AskProjects';
import { LegalLinks } from './LegalPages';

export const ASK_PROJECTS_PATH = '/demos/ask-projects';

export function isAskProjectsPath(pathname: string): boolean {
  return pathname.replace(/\/+$/, '').toLowerCase() === ASK_PROJECTS_PATH;
}

/** The "Ask my projects" demo as a page of its own, like the other entries under /demos/. */
export default function AskProjectsPage() {
  useEffect(() => {
    document.title = `Ask my projects – ${profile.name}`;
  }, []);

  return (
    <TooltipProvider delay={250}>
      <div className="mx-auto min-h-screen max-w-3xl px-6 py-14 sm:px-10 sm:py-20">
        <a
          href="/#demos"
          className="-ml-1 inline-flex items-center gap-1.5 rounded-sm px-1 text-sm font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeftIcon className="size-4" aria-hidden="true" />
          {profile.name}
        </a>
        <main id="main" className="mt-10">
          <h1 className="mb-4 text-3xl font-semibold tracking-[-0.03em]">Ask my projects</h1>
          <AskProjects />
        </main>
        <LegalLinks className="mt-16" />
      </div>
    </TooltipProvider>
  );
}
