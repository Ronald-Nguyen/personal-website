import { ArrowUpRightIcon } from 'lucide-react';
import Section from './Section';

// Demos hosted on this site (see frontend/nginx.conf and demos/README.md).
const DEMOS = [
  { title: 'Ask my projects', href: '/demos/ask-projects/' },
  { title: 'XR-Meeting', href: '/demos/xr-meeting/' },
  { title: 'Pokédex', href: '/demos/pokedex/' },
  { title: 'CoupleBubble', href: '/demos/couplebubble/' },
];

export default function Demos() {
  return (
    <Section id="demos" title="Demos">
      <ul className="flex flex-col gap-2">
        {DEMOS.map((demo) => (
          <li
            key={demo.href}
            className="group relative -mx-4 rounded-xl px-4 py-4 transition-colors hover:bg-muted/70 has-[a:focus-visible]:bg-muted/70"
          >
            <h3 className="font-medium leading-6">
              <a
                href={demo.href}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-baseline gap-1 rounded-sm outline-none after:absolute after:inset-0 after:rounded-xl focus-visible:after:ring-2 focus-visible:after:ring-ring group-hover:text-primary"
              >
                {demo.title}
                <ArrowUpRightIcon
                  aria-hidden="true"
                  className="size-4 shrink-0 translate-y-0.5 transition-transform duration-200 ease-out group-hover:translate-x-0.5 group-hover:-translate-y-0"
                />
                <span className="sr-only">(opens in a new tab)</span>
              </a>
            </h3>
          </li>
        ))}
      </ul>
    </Section>
  );
}
