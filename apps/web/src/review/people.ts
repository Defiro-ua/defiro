type Named = { name: string; jobTitle: string | null }

/** «Ana Ferreira, Técnica Superior»: a name always with its job title, when there is one */
export const withJobTitle = ({ name, jobTitle }: Named) => [name, jobTitle].filter(Boolean).join(', ')

export const firstName = (name: string) => name.split(' ')[0]
