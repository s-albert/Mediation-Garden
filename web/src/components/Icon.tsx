import type { SVGProps } from 'react';
import { ICONS, type IconName } from './iconData';

interface IconProps extends Omit<SVGProps<SVGSVGElement>, 'name'> {
  name: IconName;
  size?: number;
}

export function Icon({ name, size = 20, ...props }: IconProps) {
  const def = ICONS[name];
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      viewBox={def.viewBox}
      width={size}
      height={size}
      aria-hidden="true"
      focusable="false"
      {...props}
    >
      {def.paths.map((p, idx) => (
        <path key={idx} {...p} />
      ))}
    </svg>
  );
}

export type { IconName };
