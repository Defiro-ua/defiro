import { describe, expect, it } from 'vitest'
import type { Question } from '../api/newRequests'
import {
  answersOf,
  dateFromText,
  fileProblem,
  isNeeded,
  sizeOf,
  maskDate,
  maskIban,
  maskNif,
  maskTime,
  problemOf,
  problems,
  shown,
  timeKey,
  typedOf,
  type Typed,
} from './answers'

const q = (id: string, label: string, type: string, required = true, options: string[] = []): Question => ({ id, label, type, required, options })

// Part of the form of «Ajudas de custo», with the prototype's ids
const motivo = q('motivo', 'Motivo', 'single-choice', true, ['Formação', 'Reunião', 'Serviço externo'])
const destino = q('destino', 'Destino', 'short-text')
const desc = q('desc', 'Descrição', 'long-text', false)
const partida = q('partida', 'Partida', 'date-time')
const regresso = { ...q('regresso', 'Regresso', 'date-time'), after: 'partida' }
const certIni = q('certIni', 'Início do certificado', 'date')
const km = q('km', 'Quilómetros', 'number', false)
const viatura = q('viatura', 'Viatura própria', 'yes-no', false)
const nif = q('nif', 'NIF', 'nif')
const iban = q('iban', 'IBAN', 'iban')
const outros = q('outros', 'Outros documentos', 'files', false)
const form = [motivo, destino, desc, partida, regresso, certIni, km, viatura, nif, iban, outros]

const complete = (): Typed => ({
  motivo: 'Formação',
  destino: ' Lisboa ',
  desc: '',
  partida: '08/11/2026',
  [timeKey('partida')]: '07:30',
  regresso: '10/11/2026',
  [timeKey('regresso')]: '19:40',
  certIni: '08/11/2026',
  km: '312,5',
  viatura: 'não',
  nif: '234 567 414',
  iban: 'PT50 0035 0000 1234 5678 9016 3',
})

describe('what is typed in the form', () => {
  it('groups the NIF and the IBAN while they are typed', () => {
    expect(maskNif('234567414')).toBe('234 567 414')
    expect(maskNif('2345a67-4149')).toBe('234 567 414')
    expect(maskIban('pt50003500001234567890163')).toBe('PT50 0035 0000 1234 5678 9016 3')
  })

  it('writes the slashes of a date and the colon of a time', () => {
    expect(maskDate('08112026')).toBe('08/11/2026')
    expect(maskDate('081')).toBe('08/1')
    expect(maskTime('0730')).toBe('07:30')
  })

  it('reads a date only if it is a day of the calendar', () => {
    expect(dateFromText('08/11/2026')).toBe('2026-11-08')
    expect(dateFromText('29/02/2028')).toBe('2028-02-29')
    expect(dateFromText('31/02/2026')).toBe('')
    expect(dateFromText('8/11/2026')).toBe('')
  })

  it('finds nothing wrong in a complete request', () => {
    expect(problems(form, complete())).toEqual({})
  })

  it('says what is missing, as the Engine says it', () => {
    expect(problems(form, {})).toEqual({
      motivo: 'Escolha uma opção em «Motivo».',
      destino: 'Preencha «Destino».',
      partida: 'Indique a data e a hora de partida.',
      regresso: 'Indique a data e a hora de regresso.',
      certIni: 'Indique a data de início do certificado.',
      nif: 'Indique o NIF.',
      iban: 'Indique o IBAN.',
    })
  })

  it('points out a NIF or an IBAN that is not right', () => {
    expect(problemOf(nif, { nif: '12345678' })).toBe('O NIF tem 9 algarismos.')
    expect(problemOf(nif, { nif: '234 567 418' })).toBe('O NIF não é válido. Confirme os algarismos.')
    // Its check digit works out, but no NIF starts with 0
    expect(problemOf(nif, { nif: '000 000 000' })).toBe('O NIF não é válido. Confirme os algarismos.')
    expect(problemOf(iban, { iban: 'PT5000350000123456789016' })).toBe('O IBAN português começa por PT50 e tem 25 caracteres.')
    expect(problemOf(iban, { iban: 'ES50003500001234567890163' })).toBe('O IBAN português começa por PT50 e tem 25 caracteres.')
    expect(problemOf(iban, { iban: 'PT50 0035 0000 1234 5678 9015 4' })).toBe('O IBAN não é válido. Confirme os algarismos.')
  })

  it('points out a date that does not exist, one written wrongly, and a time written wrongly', () => {
    expect(problemOf(partida, { partida: '31/02/2026', [timeKey('partida')]: '07:30' })).toBe('A data de partida não é possível.')
    expect(problemOf(certIni, { certIni: '8/11/26' })).toBe('Escreva a data com dia, mês e ano: dd/mm/aaaa, por exemplo 12/10/2026.')
    expect(problemOf(partida, { partida: '08/11/2026', [timeKey('partida')]: '25:00' })).toBe(
      'Escreva a hora com 4 algarismos, de 00:00 a 23:59, por exemplo 08:30.',
    )
    expect(problemOf(partida, { partida: '08/11/2026' })).toBe('Indique a hora de partida.')
    expect(problemOf(partida, { [timeKey('partida')]: '07:30' })).toBe('Indique a data de partida.')
  })

  it('points out a period that ends before it starts, and takes one that ends as it starts', () => {
    const typed = { ...complete(), regresso: '08/11/2026', [timeKey('regresso')]: '07:29' }

    expect(problems(form, typed)).toEqual({ regresso: '«Regresso» não pode ser antes de «Partida».' })
    expect(problems(form, { ...typed, [timeKey('regresso')]: '07:30' })).toEqual({})
  })

  it('takes two dates that are not a period in any order, whatever their ids', () => {
    const typed = { partida: '10/11/2026', [timeKey('partida')]: '19:40', regresso: '08/11/2026', [timeKey('regresso')]: '07:30' }

    expect(problems([partida, q('regresso', 'Regresso', 'date-time')], typed)).toEqual({})
  })

  it('needs the start of a period when it needs its end (UC13, criterion 5)', () => {
    const start = q('a', 'Início', 'date', false)
    const end = { ...q('b', 'Fim', 'date'), after: 'a' }

    expect(isNeeded(start, [start, end])).toBe(true)
    expect(problems([start, end], { b: '08/11/2026' })).toEqual({ a: 'Indique a data de início.' })
    expect(isNeeded(start, [start, { ...end, required: false }])).toBe(false)
  })

  it('points out a number or a choice that is not one', () => {
    expect(problemOf(km, { km: 'trezentos' })).toBe('«Quilómetros» tem de ser um número.')
    expect(problemOf(km, { km: '312.5' })).toBe('Em «Quilómetros», as casas decimais vão depois de uma vírgula, por exemplo 12,5.')
    expect(problemOf(motivo, { motivo: 'Passeio' })).toBe('Escolha uma das opções de «Motivo».')
  })

  it('gives the answers as the Engine takes them', () => {
    expect(answersOf(form, complete())).toEqual({
      motivo: 'Formação',
      destino: 'Lisboa',
      desc: null,
      partida: '2026-11-08T07:30',
      regresso: '2026-11-10T19:40',
      certIni: '2026-11-08',
      km: 312.5,
      viatura: false,
      nif: '234567414',
      iban: 'PT50003500001234567890163',
    })
  })

  it('reads a number as it is written in Portugal: a point between thousands, a comma before decimals', () => {
    const typedAs = (km: string) => answersOf(form, { ...complete(), km })

    expect(typedAs('1.500').km).toBe(1500)
    expect(typedAs('1.500,25').km).toBe(1500.25)
    expect(typedAs('-12,5').km).toBe(-12.5)
    expect(problemOf(km, { km: '1.500' })).toBe('')
    expect(problemOf(km, { km: '1.50' })).toBe('Em «Quilómetros», as casas decimais vão depois de uma vírgula, por exemplo 12,5.')
  })

  it('shows each answer in the summary as it was typed', () => {
    const typed = complete()
    expect(shown(partida, typed)).toBe('08/11/2026 07:30')
    expect(shown(viatura, typed)).toBe('Não')
    expect(shown(desc, typed)).toBe('Sem resposta')
  })

  it('asks for a file in a required files question, and shows the names of its files', () => {
    const certificado = q('certificado', 'Certificado de presença', 'files')
    const attached = [
      { id: 'f1', field: 'outros', filename: 'convocatoria.pdf', size: 1200 },
      { id: 'f2', field: 'outros', filename: 'programa.pdf', size: 800 },
    ]

    expect(problems([certificado, outros], {}, attached)).toEqual({ certificado: 'Junte um ficheiro em «Certificado de presença».' })
    expect(problems([certificado], {}, [{ id: 'f3', field: 'certificado', filename: 'certificado.pdf', size: 900 }])).toEqual({})
    expect(shown(outros, {}, attached)).toBe('convocatoria.pdf, programa.pdf')
    expect(shown(certificado, {}, attached)).toBe('Sem ficheiros')
    expect(answersOf([certificado, outros, destino], { destino: 'Lisboa' })).toEqual({ destino: 'Lisboa' })
  })

  it('points out a certificate that ends before it starts, and takes one of a day', () => {
    const certFim = { ...q('certFim', 'Fim do certificado', 'date'), after: 'certIni' }

    expect(problems([certIni, certFim], { certIni: '09/11/2026', certFim: '08/11/2026' })).toEqual({
      certFim: '«Fim do certificado» não pode ser antes de «Início do certificado».',
    })
    expect(problems([certIni, certFim], { certIni: '09/11/2026', certFim: '09/11/2026' })).toEqual({})
  })

  it('checks a file before sending it, as the Engine does', () => {
    expect(fileProblem({ name: 'certificado.PDF', size: 2048 })).toBe('')
    expect(fileProblem({ name: 'recibo.jpeg', size: 2048 })).toBe('')
    expect(fileProblem({ name: 'programa.docx', size: 2048 })).toBe('Não foi possível juntar «programa.docx»: não é PDF, JPG nem PNG.')
    expect(fileProblem({ name: 'vazio.pdf', size: 0 })).toBe('Não foi possível juntar «vazio.pdf»: está vazio.')
    expect(fileProblem({ name: 'scan.pdf', size: 10 * 1024 * 1024 + 1 })).toBe('Não foi possível juntar «scan.pdf»: tem mais de 10 MB.')
  })

  it('writes the size of a file as people read it', () => {
    expect(sizeOf(240 * 1024)).toBe('240 KB')
    expect(sizeOf(100)).toBe('1 KB')
    expect(sizeOf(2.4 * 1024 * 1024)).toBe('2,4 MB')
  })
})

describe('the answers of a returned request, to correct them (UC20)', () => {
  it('are typed again as the requester typed them', () => {
    const { desc: _blank, ...typed } = complete()

    expect(typedOf(form, answersOf(form, complete()))).toEqual({ ...typed, destino: 'Lisboa' })
  })

  it('show a NIF and an IBAN kept without spaces in their groups, and a yes as «sim»', () => {
    expect(typedOf(form, { nif: '234567414', iban: 'PT50003500001234567890163', viatura: true })).toEqual({
      nif: '234 567 414',
      iban: 'PT50 0035 0000 1234 5678 9016 3',
      viatura: 'sim',
    })
  })

  it('go back as the Engine kept them when nobody edited them, such as a time with seconds', () => {
    const kept = { partida: '2026-11-08T07:30:45', regresso: '2026-11-10T19:40:15' }
    const asked = form.filter((q) => q.id in kept)
    const typed = typedOf(asked, kept)

    expect(answersOf(asked, typed, kept)).toEqual(kept)
    expect(answersOf(asked, { ...typed, 'regresso-hora': '19:10' }, kept)).toEqual({ ...kept, regresso: '2026-11-10T19:10' })
    expect(answersOf(asked, { ...typed, regresso: '11/11/2026' }, kept)).toEqual({ ...kept, regresso: '2026-11-11T19:40' })
  })

  it('leave out the questions with no answer, and files, which are not typed', () => {
    expect(typedOf(form, { destino: null, outros: ['f1'] })).toEqual({})
  })
})
