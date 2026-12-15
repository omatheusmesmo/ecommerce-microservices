(function () {
  var base = location.pathname.replace(/\/+$/, '');
  var form = document.getElementById('form');
  var message = document.getElementById('message');
  var button = document.getElementById('pay');
  var checkout = null;

  var answers = {
    APPROVED: 'Pagamento aprovado. Obrigado!',
    PROCESSING: 'Pagamento recebido. Estamos aguardando a confirmação do banco.',
    DECLINED: 'O cartão foi recusado. Tente outro cartão.',
    DECLINED_FINAL: 'O cartão foi recusado e não há mais tentativas. O pedido foi cancelado.',
    UNCERTAIN: 'Não conseguimos confirmar a cobrança. Não tente de novo: fale com o suporte.',
    CLOSED: 'Este pagamento não está mais disponível.',
    INSTALLMENT_TOO_SMALL: 'Cada parcela precisa ser de pelo menos R$ 10,00.'
  };

  function say(text) { message.textContent = text; }

  function money(value) {
    return Number(value).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
  }

  async function start() {
    var response = await fetch(base + '/info', { cache: 'no-store' });
    if (!response.ok) { say(answers.CLOSED); document.getElementById('total').textContent = ''; return; }
    var info = await response.json();
    document.getElementById('total').textContent = 'Total: ' + money(info.amount);
    var select = document.getElementById('installments');
    for (var i = 1; i <= info.maxInstallments; i++) {
      var option = document.createElement('option');
      option.value = i;
      option.textContent = i + 'x de ' + money(info.amount / i);
      select.appendChild(option);
    }
    checkout = AbacatePay.create({ publicKey: info.publicKey, amount: info.amountInCents, locale: 'pt' });
    await checkout.mount('#card');
    form.hidden = false;
  }

  form.addEventListener('submit', async function (event) {
    event.preventDefault();
    button.disabled = true;
    say('Processando...');
    var payer = {
      name: document.getElementById('name').value.trim(),
      email: document.getElementById('email').value.trim(),
      taxId: document.getElementById('taxId').value.trim(),
      cellphone: document.getElementById('cellphone').value.trim()
    };
    try {
      var tokenized = await checkout.tokenize(payer);
      var response = await fetch(base + '/card', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        cache: 'no-store',
        body: JSON.stringify({
          cardToken: tokenized.token,
          installments: Number(document.getElementById('installments').value),
          payer: payer
        })
      });
      var answer = await response.json().catch(function () { return {}; });
      say(answers[answer.status] || 'Não foi possível concluir o pagamento. Revise os dados.');
      if (answer.status === 'APPROVED' || answer.status === 'PROCESSING' || answer.status === 'DECLINED_FINAL' || answer.status === 'UNCERTAIN') {
        form.hidden = true;
        return;
      }
    } catch (error) {
      say(error && error.message ? error.message : 'Não foi possível concluir o pagamento.');
    }
    button.disabled = false;
  });

  start().catch(function () { say(answers.CLOSED); });
})();
