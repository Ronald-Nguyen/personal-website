import { ArrowUpRightIcon, ChevronDownIcon } from 'lucide-react';
import Section from './Section';
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from './ui/collapsible';

interface Variant {
  title: string;
  description: string;
  href: string;
}

// A demo is either a single link or a choice between several variants.
type Demo = { title: string; href: string } | { title: string; variants: Variant[] };

// Demos hosted on this site (see frontend/nginx.conf and demos/README.md).
const DEMOS: Demo[] = [
  { title: 'Ask my projects', href: '/demos/ask-projects/' },
  { title: 'XR-Meeting', href: '/demos/xr-meeting/' },
  { title: 'Pokédex', href: '/demos/pokedex/' },
  {
    title: 'CoupleBubble',
    variants: [
      { title: '2D mockup', description: 'Clickable app screens', href: '/demos/couplebubble/' },
      { title: '3D room', description: 'Experimental Three.js prototype', href: '/demos/couplebubble3d/' },
    ],
  },
];

const ROW =
  'group relative -mx-4 rounded-xl px-4 py-4 transition-colors hover:bg-muted/70 has-[a:focus-visible]:bg-muted/70 has-[button:focus-visible]:bg-muted/70';
// The link/button covers the whole row (::after), so the entire card is clickable.
const STRETCH =
  'rounded-sm outline-none after:absolute after:inset-0 after:rounded-xl focus-visible:after:ring-2 focus-visible:after:ring-ring group-hover:text-primary';

function ExternalArrow() {
  return (
    <ArrowUpRightIcon
      aria-hidden="true"
      className="size-4 shrink-0 translate-y-0.5 transition-transform duration-200 ease-out group-hover:translate-x-0.5 group-hover:-translate-y-0"
    />
  );
}

function DemoLink({ title, href }: { title: string; href: string }) {
  return (
    <li className={ROW}>
      <h3 className="font-medium leading-6">
        <a
          href={href}
          target="_blank"
          rel="noopener noreferrer"
          className={`inline-flex items-baseline gap-1 ${STRETCH}`}
        >
          {title}
          <ExternalArrow />
          <span className="sr-only">(opens in a new tab)</span>
        </a>
      </h3>
    </li>
  );
}

function DemoChoice({ title, variants }: { title: string; variants: Variant[] }) {
  return (
    <li className={ROW}>
      <Collapsible>
        <h3 className="font-medium leading-6">
          <CollapsibleTrigger
            className={`group/trigger inline-flex cursor-pointer items-baseline gap-1 ${STRETCH}`}
          >
            {title}
            <ChevronDownIcon
              aria-hidden="true"
              className="size-4 shrink-0 translate-y-0.5 transition-transform duration-200 ease-out group-data-[panel-open]/trigger:rotate-180"
            />
            <span className="sr-only">(choose a version)</span>
          </CollapsibleTrigger>
        </h3>
        <CollapsibleContent>
          {/* "relative" lifts the links above the row's stretched trigger. */}
          <ul className="relative mt-3 flex flex-col gap-1">
            {variants.map((variant) => (
              <li key={variant.href}>
                <a
                  href={variant.href}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="group/variant -mx-2 flex flex-col rounded-lg px-2 py-2 outline-none transition-colors hover:bg-background focus-visible:ring-2 focus-visible:ring-ring"
                >
                  <span className="inline-flex items-baseline gap-1 text-sm font-medium group-hover/variant:text-primary">
                    {variant.title}
                    <ArrowUpRightIcon
                      aria-hidden="true"
                      className="size-3.5 shrink-0 translate-y-0.5 transition-transform duration-200 ease-out group-hover/variant:translate-x-0.5 group-hover/variant:-translate-y-0"
                    />
                    <span className="sr-only">(opens in a new tab)</span>
                  </span>
                  <span className="text-sm text-muted-foreground">{variant.description}</span>
                </a>
              </li>
            ))}
          </ul>
        </CollapsibleContent>
      </Collapsible>
    </li>
  );
}

export default function Demos() {
  return (
    <Section id="demos" title="Demos">
      <ul className="flex flex-col gap-2">
        {DEMOS.map((demo) =>
          'variants' in demo ? (
            <DemoChoice key={demo.title} title={demo.title} variants={demo.variants} />
          ) : (
            <DemoLink key={demo.href} title={demo.title} href={demo.href} />
          ),
        )}
      </ul>
    </Section>
  );
}
