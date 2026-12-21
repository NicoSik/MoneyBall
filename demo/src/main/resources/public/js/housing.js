/**
 * Housing calculator: what a home can cost under the Norwegian lending rules,
 * financed with minimum equity or more, using the money on the holdings page.
 *
 * All the arithmetic is on the server (`HousingCalculator`), in BigDecimal.
 * This module only keeps the form, sends it, and draws the answer. The form is
 * rendered once and never re-rendered, so typing never loses focus; only the
 * results below it are replaced.
 */

import { api } from './api.js';
import { escapeHtml, qs, setHtml } from './dom.js';
import { safeStore } from './state.js';
import * as fmt from './format.js';

const STORE_KEY = 'ticker.housing';
const kr = fmt.nok;

/**
 * The buyer in the brief. Rates here are percentages, as typed; they become
 * shares on the way to the server. Empty money fields mean "use my holdings".
 */
const DEFAULTS = {
    annualIncome: 620000,
    netMonthlyIncome: 38000,
    livingCosts: 15000,
    studentLoan: 680000,
    studentLoanRate: 5.5,
    studentLoanYears: 20,
    otherDebt: 0,
    otherDebtMonthly: 0,
    price: 3000000,
    ownership: 'SELVEIER',
    sharedDebt: 0,
    monthlyCommonCosts: 0,
    rate: 5.5,
    years: 30,
    buffer: 100000,
    guarantee: 0,
    extraEquity: 0,
    expectedReturn: 7,
    cash: '',
    investments: '',
    unrealizedGain: '',
    monthlySavingBeforeJob: 2000,
    monthlySavingWithJob: 10000,
    jobStart: '2027-08-01',
    purchaseDate: '2028-01-01',
    scenarioExtraMonthlySaving: 2000,
    scenarioStudentLoanReduction: 100000,
    scenarioMarketFall: 30,
};

/** Typed as percentages, sent as shares. */
const PERCENT_FIELDS = new Set(['studentLoanRate', 'rate', 'expectedReturn', 'scenarioMarketFall']);

let inputs = { ...DEFAULTS };
let request = null;
let timer = null;

export function renderHousingView(main) {
    inputs = { ...DEFAULTS, ...readStored() };
    setHtml(main, markup());
    const form = qs('#hc-form', main);
    form.addEventListener('input', () => {
        inputs = readForm(form);
        safeStore(STORE_KEY, JSON.stringify(inputs));
        clearTimeout(timer);
        timer = setTimeout(() => calculate(main), 250);
    });
    form.addEventListener('submit', (event) => event.preventDefault());
    qs('#hc-reset', main).addEventListener('click', () => {
        inputs = { ...DEFAULTS };
        safeStore(STORE_KEY, JSON.stringify(inputs));
        renderHousingView(main);
    });
    calculate(main);
}

// ================================================================== requests

async function calculate(main) {
    request?.abort();
    request = new AbortController();
    const { signal } = request;
    try {
        const response = await api.housing(toBody(inputs), signal);
        if (signal.aborted) return;
        showHoldings(main, response.holdings);
        setHtml(qs('#hc-results', main), results(response.result, response.inputs, response.rates));
    } catch (error) {
        if (error.name === 'AbortError' || signal.aborted) return;
        setHtml(qs('#hc-results', main),
            `<p class="banner" role="alert"><span>${escapeHtml(error.message)}</span></p>`);
    }
}

function toBody(values) {
    const body = {};
    for (const [key, value] of Object.entries(values)) {
        if (value === '' || value === null || value === undefined) continue;
        if (key === 'ownership' || key === 'jobStart' || key === 'purchaseDate') {
            body[key] = value;
        } else if (PERCENT_FIELDS.has(key)) {
            // toPrecision drops float noise: 7.2 / 100 is 0.07200000000000001.
            body[key] = String(Number((Number(value) / 100).toPrecision(12)));
        } else {
            body[key] = String(value);
        }
    }
    return body;
}

function readForm(form) {
    const values = {};
    for (const element of form.elements) {
        if (!element.name) continue;
        values[element.name] = element.value.trim();
    }
    return values;
}

function readStored() {
    try {
        return JSON.parse(localStorage.getItem(STORE_KEY)) ?? {};
    } catch {
        return {};
    }
}

/** The holdings figures go in as placeholders, so an empty field shows what it will use. */
function showHoldings(main, holdings) {
    const placeholders = {
        cash: holdings.cash, investments: holdings.investments, unrealizedGain: holdings.unrealizedGain,
    };
    for (const [name, value] of Object.entries(placeholders)) {
        const input = qs(`[name="${name}"]`, main);
        if (input) input.placeholder = `${Math.round(Number(value))} from holdings`;
    }
}

// ==================================================================== markup

function markup() {
    return `
    <section aria-labelledby="hc-heading">
        <p class="hero__eyebrow">Housing calculator</p>
        <h1 class="hero__symbol" id="hc-heading">What you can buy</h1>
        <div id="hc-results" aria-live="polite">
            <p class="hero__price">${fmt.EMPTY}</p>
            <p class="note">Calculating.</p>
        </div>

        <form id="hc-form" class="cards" novalidate>
            ${card('Income and debt', `
                ${row(field('annualIncome', 'Gross salary per year'), field('netMonthlyIncome', 'Net pay per month'))}
                ${row(field('studentLoan', 'Student loan'), field('otherDebt', 'Other debt and credit limits'))}
                ${field('otherDebtMonthly', 'Other debt payments per month')}
                ${row(field('studentLoanRate', 'Student loan rate %', '0.01'),
                      field('studentLoanYears', 'Student loan years', '1'))}
                ${field('livingCosts', 'Living costs per month, without housing')}
                <p class="note">The stress test checks that net pay covers living costs and all debt at the stress rate.</p>`)}

            ${card('The home', `
                ${row(field('price', 'Price'), select('ownership', 'Ownership',
                      [['SELVEIER', 'Selveier'], ['BORETTSLAG', 'Borettslag']]))}
                ${row(field('sharedDebt', 'Shared debt (fellesgjeld)'), field('monthlyCommonCosts', 'Common costs per month'))}
                ${row(field('rate', 'Mortgage rate %', '0.01'), field('years', 'Years', '1'))}`)}

            ${card('Your money', `
                ${row(field('cash', 'Bank balances'), field('investments', 'Investments'))}
                ${row(field('unrealizedGain', 'Unrealised gain', '1000', 'number', true), field('expectedReturn', 'Expected return %', '0.1'))}
                ${row(field('buffer', 'Buffer to keep'), field('guarantee', 'Guarantee (kausjon)'))}
                ${field('extraEquity', 'Extra equity above the minimum')}
                <p class="note">Leave bank balances, investments and gain empty to use your holdings.
                    Gains in an ASK are not taxed when you sell; enter only the gain outside it.</p>`)}

            ${card('Until you buy', `
                ${row(field('jobStart', 'Job starts', null, 'date'), field('purchaseDate', 'Purchase', null, 'date'))}
                ${row(field('monthlySavingBeforeJob', 'Saving per month before'),
                      field('monthlySavingWithJob', 'Saving per month with the job'))}
                <h3 class="field__label" style="margin-top:var(--space-4)">What if</h3>
                ${row(field('scenarioExtraMonthlySaving', 'Saving more per month'),
                      field('scenarioStudentLoanReduction', 'Student loan lower by'))}
                ${field('scenarioMarketFall', 'Market fall before you buy %', '1')}`)}
        </form>
        <div class="button-row" style="max-width:320px">
            <button type="button" class="button button--small button--ghost" id="hc-reset">Reset to the defaults</button>
        </div>
    </section>`;
}

function card(title, body) {
    return `<fieldset class="card" style="min-width:0">
        <legend class="card__title" style="float:left;width:100%">${escapeHtml(title)}</legend>
        ${body}
    </fieldset>`;
}

function row(a, b) {
    return `<div class="field__row">${a}${b}</div>`;
}

function field(name, label, step = '1000', type = 'number', signed = false) {
    const stepAttr = type === 'number'
        ? ` step="${step}"${signed ? '' : ' min="0"'} inputmode="decimal"` : '';
    return `<label class="field">
        <span class="field__label">${escapeHtml(label)}</span>
        <input class="input" name="${name}" type="${type}"${stepAttr} value="${escapeHtml(inputs[name])}">
    </label>`;
}

function select(name, label, options) {
    return `<label class="field">
        <span class="field__label">${escapeHtml(label)}</span>
        <select class="select" name="${name}">
            ${options.map(([value, text]) =>
                `<option value="${value}"${inputs[name] === value ? ' selected' : ''}>${escapeHtml(text)}</option>`).join('')}
        </select>
    </label>`;
}

// =================================================================== results

function limitText(limit, rates) {
    if (limit === 'INCOME') {
        return `Limited by income: total debt may be at most ${Number(rates.debtToIncome)} × your salary.`;
    }
    if (limit === 'EQUITY') {
        return `Limited by equity: you need ${pct((1 - Number(rates.maxLtv)) * 100)} of the price, plus costs, `
            + 'from your own money.';
    }
    return 'Limited by the stress test: the payment at the stress rate must fit your budget.';
}

/**
 * The answer in words: can you buy at this price, how much equity to put in,
 * and what it costs a month. Everything here is read from the result.
 */
function verdict(r, sent) {
    const p = r.purchase;
    const min = p.minimum;
    const buy = p.affordable
        ? `<strong>Yes, you can buy at ${kr(p.price)}.</strong> You need ${kr(min.equity)} in equity and
           ${kr(p.costs)} in costs, and keep ${kr(Number(min.leftAfter) + Number(sent.buffer))} with the minimum.`
        : `<strong>Not at ${kr(p.price)}.</strong> You are ${kr(-Number(min.leftAfter))} short of the minimum
           equity and costs. The most you can pay is ${kr(r.maxPrice.price)}.`;
    const expected = Number(sent.expectedReturn) * 100;
    const breakEven = Number(r.breakEvenReturnPercent);
    let equity = '';
    if (p.affordable && expected > 0) {
        equity = expected > breakEven
            ? `Put in the minimum equity and keep the rest invested: you expect ${pct(expected)}, and paying
               the loan down earns ${pct(breakEven)} before tax. A fall in the market is the risk.`
            : `Put in more equity: paying the loan down earns ${pct(breakEven)} before tax, more than the
               ${pct(expected)} you expect from investing.`;
    }
    const monthly = p.affordable
        ? `With the minimum, housing and loans cost ${kr(min.monthlyTotal)} a month
           (${pct(min.shareOfNetIncomePercent)} of net pay), and ${kr(min.monthlyTotalStress)} if rates
           rise to ${pct(r.stressRatePercent)}.`
        : '';
    return `<div class="card" style="margin-top:var(--space-4)">
        <p>${buy}</p>
        ${equity ? `<p style="margin-top:var(--space-2)">${equity}</p>` : ''}
        ${monthly ? `<p class="note" style="margin-top:var(--space-2)">${monthly}</p>` : ''}
    </div>`;
}

function results(r, sent, rates) {
    const p = r.purchase;
    const buffer = Number(sent.buffer);
    const share = (value) => pct(Number(value) * 100);
    return `
        <p class="hero__price">${kr(r.maxPrice.price)}</p>
        <p class="note">${limitText(r.maxPrice.limitedBy, rates)}</p>
        ${verdict(r, sent)}

        <div class="summary">
            ${tile('Money for the purchase (K)', kr(r.equityAvailable),
                   `${kr(r.available)} − ${kr(r.gainTax)} tax − ${kr(buffer)} buffer`)}
            ${tile('Debt room (G)', kr(r.debtRoom), '5 × salary − existing debt')}
            ${tile('Stress rate', `${pct(r.stressRatePercent)}`,
                   r.maxLoanByStress === null ? 'Enter net pay to run the test' : `Carries a loan of ${kr(r.maxLoanByStress)}`)}
            ${tile('Return that beats paying down', pct(r.breakEvenReturnPercent),
                   'Before tax, after the interest deduction')}
        </div>

        <div class="stats" style="margin-top:var(--space-4)">
            ${stat('Limit by income', kr(r.maxPrice.byIncome))}
            ${stat('Limit by equity', kr(r.maxPrice.byEquity))}
            ${stat('Limit by stress test', kr(r.maxPrice.byStress))}
            ${stat('Saved until purchase', kr(r.savings))}
        </div>

        <section class="section" aria-labelledby="hc-options">
            <h2 class="section__title" id="hc-options">${kr(p.price)} — minimum equity or more</h2>
            ${p.affordable ? '' : `<p class="banner" role="alert"><span>You are ${kr(-Number(p.minimum.leftAfter))}
                short of the minimum equity and costs at this price.</span></p>`}
            <p class="note" style="margin-bottom:var(--space-3)">
                Costs on top of the price: ${kr(p.costs)}${sent.ownership === 'SELVEIER'
                    ? ` in document duty (${share(rates.documentDuty)})` : ''}.
            </p>
            <div class="table__wrap">
                <table class="table table--compare">
                    <thead><tr><th scope="col"></th>
                        <th scope="col" class="num">Minimum</th>
                        <th scope="col" class="num">Your choice</th>
                        <th scope="col" class="num">All you can</th></tr></thead>
                    <tbody>
                        ${optionRow('Equity', p, (o) => kr(o.equity))}
                        ${optionRow('Loan', p, (o) => kr(o.loan))}
                        ${optionRow('Loan-to-value', p, (o) => pct(o.ltvPercent))}
                        ${optionRow('Money left, with buffer', p, (o) => kr(Number(o.leftAfter) + buffer))}
                        ${optionRow('Mortgage per month', p, (o) => kr(o.monthly))}
                        ${optionRow('Interest only per month', p, (o) =>
                            o.interestOnlyMonthly === null
                                ? `Not allowed over ${share(rates.interestOnlyLtv)}` : kr(o.interestOnlyMonthly))}
                        ${optionRow(`Mortgage at ${pct(r.stressRatePercent)}`, p, (o) => kr(o.stressMonthly))}
                        ${optionRow('All housing and loans per month', p, (o) => kr(o.monthlyTotal))}
                        ${optionRow('Share of net pay', p, (o) => pct(o.shareOfNetIncomePercent))}
                        ${optionRow('The same in the stress test', p, (o) =>
                            `${kr(o.monthlyTotalStress)} · ${pct(o.shareOfNetIncomeStressPercent)}`)}
                    </tbody>
                </table>
            </div>
            ${[p.minimum, p.chosen, p.maximum].some((o) => !o.meetsRepaymentRule) ? `
                <p class="banner" style="margin-top:var(--space-3)"><span>Over ${share(rates.interestOnlyLtv)}
                loan-to-value, the first year must repay at least the lower of ${share(rates.minRepaymentShare)}
                of the loan and a ${rates.referenceYears}-year annuity. This term repays less.</span></p>` : ''}
            <p class="note" style="margin-top:var(--space-3)">Interest only needs a loan-to-value of
                ${share(rates.interestOnlyLtv)} or less, and the bank can still say no. Tax on share gains is
                ${share(rates.shareGainTax)}.</p>
        </section>

        <section class="section" aria-labelledby="hc-scenarios">
            <h2 class="section__title" id="hc-scenarios">What would change the maximum price</h2>
            <div class="table__wrap">
                <table class="table table--compare">
                    <thead><tr><th scope="col">If</th><th scope="col" class="num">K</th>
                        <th scope="col" class="num">Maximum price</th><th scope="col" class="num">Change</th></tr></thead>
                    <tbody>${r.scenarios.map((s) => scenarioRow(s, sent)).join('')}</tbody>
                </table>
            </div>
        </section>

        <p class="note" style="margin-top:var(--space-5)">
            Rules: loan at most ${share(rates.maxLtv)} of value, debt at most ${Number(rates.debtToIncome)} × salary,
            stress test at the rate + ${share(rates.stressAddition)} but at least ${share(rates.stressFloor)}.
            Checked against regjeringen.no and the 2027 budget on 18 Dec 2026; no change is announced for 2027.
            Banks may lend outside these rules on up to 10 % of their loans each quarter (8 % in Oslo),
            but do not plan on it. This is an estimate, not a loan offer.
        </p>`;
}

const SCENARIOS = {
    MORE_SAVING: (s) => `You save ${kr(s.scenarioExtraMonthlySaving)} more each month`,
    LOWER_STUDENT_LOAN: (s) => `The student loan is ${kr(s.scenarioStudentLoanReduction)} lower`,
    MARKET_FALL: (s) => `Investments fall ${pct(Number(s.scenarioMarketFall) * 100)} before you buy`,
};

function scenarioRow(s, sent) {
    const change = Number(s.maxPriceChange);
    const dir = fmt.direction(change);
    return `<tr>
        <td>${escapeHtml(SCENARIOS[s.id]?.(sent) ?? s.id)}</td>
        <td class="num">${kr(s.equityAvailable)}</td>
        <td class="num">${kr(s.maxPrice)}</td>
        <td class="num ${dir}">${fmt.arrow(change)} ${change > 0 ? '+' : ''}${kr(change)}</td>
    </tr>`;
}

function optionRow(label, purchase, cell) {
    return `<tr><th scope="row">${escapeHtml(label)}</th>
        <td class="num">${cell(purchase.minimum)}</td>
        <td class="num">${cell(purchase.chosen)}</td>
        <td class="num">${cell(purchase.maximum)}</td></tr>`;
}

function tile(label, value, hint) {
    return `<div class="summary__item">
        <p class="summary__label">${escapeHtml(label)}</p>
        <p class="summary__value">${value}</p>
        <p class="note" style="margin-top:var(--space-2)">${escapeHtml(hint)}</p>
    </div>`;
}

function stat(label, value) {
    return `<div class="stat"><span class="stat__label">${escapeHtml(label)}</span>
        <span class="stat__value">${value}</span></div>`;
}

function pct(value) {
    const n = Number(value);
    if (value === null || value === undefined || !Number.isFinite(n)) return fmt.EMPTY;
    return `${n.toLocaleString('nb-NO', { maximumFractionDigits: 2 })} %`;
}

/** Stops a pending calculation when the user leaves the screen. */
export function teardownHousing() {
    clearTimeout(timer);
    request?.abort();
}

