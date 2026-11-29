import { profile } from '@/profile';
import { LegalLinks } from './LegalPages';

export function Footer() {
  return (
    <footer className="max-w-[65ch] pb-16 text-[0.8125rem] leading-relaxed text-muted-foreground lg:pb-0">
      <p>
        Built with React, Tailwind CSS and shadcn/ui on a Jakarta EE and PostgreSQL backend. Set in Geist.{' '}
        <span className="tabular-nums">© {new Date().getFullYear()}</span> {profile.name}.
      </p>
      <LegalLinks className="mt-3" />
    </footer>
  );
}
